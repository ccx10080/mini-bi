<template>
  <div class="card-body" :class="{ 'is-kpi-body': card.viewType === 'kpi' }">
    <a-spin :loading="loading" class="card-spin">
      <a-alert v-if="errorMsg" type="warning" style="margin-bottom: 8px">{{ errorMsg }}</a-alert>

      <!-- 模式 1：KPI 大数字指标卡（含环比箭头 + 迷你趋势图 Sparkline） -->
      <div v-if="card.viewType === 'kpi'" class="kpi-visual">
        <div class="kpi-main-row">
          <div class="kpi-big-num tabular-nums">
            {{ kpiDisplayVal }}
            <span v-if="card.query?.unit" class="kpi-unit">{{ card.query.unit }}</span>
          </div>
          <span
            v-if="kpiMomPct !== null"
            class="kpi-trend-badge tabular-nums"
            :class="kpiMomPct >= 0 ? 'trend-up' : 'trend-down'"
          >
            {{ kpiMomPct >= 0 ? '↑' : '↓' }} {{ Math.abs(kpiMomPct).toFixed(1) }}%
          </span>
        </div>
        <div ref="sparkEl" class="kpi-sparkline" />
      </div>

      <!-- 模式 2：ECharts 图表（单击交叉联动、双击下钻、右键下钻/查看明细） -->
      <div v-else-if="card.viewType === 'chart'" class="chart-wrapper">
        <div v-if="drillStack.length > 0" class="drill-bar">
          <div class="drill-crumbs">
            <span v-for="(step, i) in drillStack" :key="`${step.dimCol}-${i}`" class="drill-crumb">
              <a class="crumb-link" @click="drillBackTo(i)">{{ step.dimLabel }}: {{ step.valueLabel }}</a>
              <span class="crumb-sep">›</span>
            </span>
            <span class="crumb-cur">{{ activeDimLabel }}</span>
          </div>
          <a-space size="mini">
            <a-button size="mini" type="text" @click="drillUp">↑ 上一层</a-button>
            <a-button size="mini" type="text" @click="resetDrill">↺ 重置</a-button>
          </a-space>
        </div>
        <div ref="chartEl" class="chart-canvas" @contextmenu.prevent />
      </div>

      <!-- 模式 3：交叉表（支持行内小计 + 条件格式正负红绿着色） -->
      <div v-else class="table-wrap">
        <table v-if="tableResult" class="mini-olap-table">
          <thead>
            <tr v-for="(hRow, rIdx) in tableResult.header" :key="rIdx">
              <th v-if="rIdx === 0" :rowspan="tableResult.header.length" :colspan="tableResult.rowLevel">
                维度
              </th>
              <th v-for="(cell, cIdx) in hRow" :key="cIdx" :colspan="cell.colSpan" :rowspan="cell.rowSpan">
                {{ cell.desc }}
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, rIdx) in tableResult.datas" :key="rIdx">
              <template v-for="(cell, cIdx) in row" :key="cIdx">
                <td
                  v-if="cell.isRow"
                  class="row-hdr"
                  :class="{
                    'sum-cell': cell.nodeType === 'none' && cell.level === 0,
                    'group-sum-cell': cell.nodeType === 'none' && cell.level > 0
                  }"
                  :rowspan="cell.rowSpan"
                  :colspan="cell.colSpan"
                >
                  {{ cell.value }}
                </td>
                <td
                  v-else
                  class="kpi-cell tabular-nums"
                  :class="[
                    { 'sum-cell': isGrandTotalRow(row), 'group-sum-cell': isGroupSubtotalRow(row) },
                    condClass(cell.value)
                  ]"
                  title="点击查看底层明细"
                  @click="onPivotCellDetail(cell)"
                >
                  {{ cell.value }}
                </td>
              </template>
            </tr>
          </tbody>
        </table>
        <a-empty v-else description="暂无数据" />
      </div>
    </a-spin>

    <ChartContextMenu
      :visible="ctxMenu.visible"
      :x="ctxMenu.x"
      :y="ctxMenu.y"
      :dim-label="ctxMenu.dimLabel"
      :value-label="ctxMenu.valueLabel"
      :targets="ctxMenu.targets"
      :show-cross-filter="true"
      @close="ctxMenu.visible = false"
      @drill="handleCtxDrill"
      @cross-filter="handleCtxCrossFilter"
      @detail="handleCtxDetail"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import * as echarts from 'echarts'
import ChartContextMenu from '@/components/ChartContextMenu.vue'
import type { DrillDetailRequest } from '@/components/DetailDrillDrawer.vue'
import type { DashboardCardConfig } from '@/api/dashboard'
import { decorateEChartsOption, getSparklineAccent, useTheme } from '@/composables/useTheme'
import type { SemanticField } from '@/api/model'
import { queryOlapChart, queryOlapTable, type DataCell, type OlapTableResult } from '@/api/olap'
import {
  getDimLabel,
  getModelDimensionsCached,
  resolveDrillTargets,
  type DrillStep,
  type DrillTargetOption
} from '@/utils/drillHierarchy'

export interface CrossFilterPayload {
  sourceCardId: string
  dimCol: string
  value: string
  label: string
}

const props = defineProps<{
  card: DashboardCardConfig
  startMonth?: string
  endMonth?: string
  refreshTick: number
  crossFilter?: CrossFilterPayload | null
}>()

const emit = defineEmits<{
  (e: 'cross-filter', payload: CrossFilterPayload): void
  (e: 'drill-detail', payload: DrillDetailRequest): void
}>()

const loading = ref(false)
const errorMsg = ref('')
const tableResult = ref<OlapTableResult | null>(null)
const chartEl = ref<HTMLElement | null>(null)
const sparkEl = ref<HTMLElement | null>(null)

const kpiDisplayVal = ref('-')
const kpiMomPct = ref<number | null>(null)

// 图表层级下钻状态
const modelDims = ref<SemanticField[]>([])
const drillStack = ref<DrillStep[]>([])
const drilledDim = ref<string | null>(null)

// 右键菜单状态
const ctxMenu = reactive({
  visible: false,
  x: 0,
  y: 0,
  dimCol: '',
  dimLabel: '',
  rawKey: '',
  valueLabel: '',
  targets: [] as DrillTargetOption[]
})

const { themeStyle, colorMode } = useTheme()

let chartInstance: echarts.ECharts | null = null
let sparkInstance: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null
let fetchSeq = 0
let lastChartXKeys: string[] = []
let lastRawChartOpt: Record<string, any> | null = null
let lastSparkPayload: { xLabels: string[]; rawPoints: number[] } | null = null

function applySparkOption() {
  if (!sparkInstance || !lastSparkPayload) return
  const accent = getSparklineAccent()
  const isDark = colorMode.value === 'dark'
  sparkInstance.setOption({
    tooltip: {
      trigger: 'axis',
      confine: true,
      backgroundColor: isDark ? 'rgba(15,23,42,0.94)' : 'rgba(255,255,255,0.96)',
      borderColor: isDark ? '#334155' : '#E2E8F0',
      textStyle: { color: isDark ? '#F1F5F9' : '#1D2129', fontSize: 12 }
    },
    grid: { left: 2, right: 2, top: 8, bottom: 2 },
    xAxis: { type: 'category', show: false, data: lastSparkPayload.xLabels },
    yAxis: { type: 'value', show: false },
    series: [
      {
        type: 'line',
        smooth: themeStyle.value !== 'business',
        symbol: 'none',
        data: lastSparkPayload.rawPoints,
        lineStyle: { color: accent.line, width: 2 },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: accent.areaTop },
            { offset: 1, color: accent.areaBottom }
          ])
        }
      }
    ]
  }, true)
  sparkInstance.resize()
}

const activeXDim = computed(() => drilledDim.value || props.card.query?.xDim || '')
const activeDimLabel = computed(() => getDimLabel(activeXDim.value, modelDims.value))

function isGrandTotalRow(row: DataCell[]) {
  return row.some((c) => c.isRow && c.nodeType === 'none' && c.level === 0)
}

function isGroupSubtotalRow(row: DataCell[]) {
  return row.some((c) => c.isRow && c.nodeType === 'none' && c.level > 0)
}

function condClass(val: string) {
  if (!val || !val.endsWith('%')) return ''
  const num = parseFloat(val.replace('%', ''))
  if (Number.isNaN(num) || num === 0) return ''
  return num > 0 ? 'cond-pos' : 'cond-neg'
}

function mergeFilters(baseFilters?: Record<string, string[]>): Record<string, string[]> {
  const merged: Record<string, string[]> = {}
  if (baseFilters) {
    for (const [k, v] of Object.entries(baseFilters)) {
      if (Array.isArray(v) && v.length > 0) merged[k] = [...v]
    }
  }
  // 叠加当前图表的层级下钻条件
  for (const step of drillStack.value) {
    merged[step.dimCol] = [step.value]
  }
  // 交叉联动仅过滤“非发起源”的其余卡片
  if (props.crossFilter && props.crossFilter.sourceCardId !== props.card.cardId) {
    merged[props.crossFilter.dimCol] = [props.crossFilter.value]
  }
  return merged
}

function extractPoint(params: any): { dimCol: string; rawKey: string; label: string } | null {
  const dimCol = activeXDim.value
  if (!dimCol) return null
  const label = String(params.name || '')
  const rawKey =
    params.data && typeof params.data === 'object' && params.data.key
      ? String(params.data.key)
      : (lastChartXKeys[params.dataIndex] || label)
  if (!rawKey) return null
  return { dimCol, rawKey, label: label || rawKey }
}

function drillInto(dimCol: string, rawKey: string, valueLabel: string, targetCol: string) {
  drillStack.value.push({
    dimCol,
    dimLabel: getDimLabel(dimCol, modelDims.value),
    value: rawKey,
    valueLabel
  })
  drilledDim.value = targetCol
  fetchData()
}

function drillUp() {
  if (drillStack.value.length === 0) return
  const last = drillStack.value.pop()!
  drilledDim.value = drillStack.value.length === 0 ? null : last.dimCol
  fetchData()
}

function drillBackTo(index: number) {
  const target = drillStack.value[index]
  if (!target) return
  drillStack.value = drillStack.value.slice(0, index)
  drilledDim.value = index === 0 ? null : target.dimCol
  fetchData()
}

function resetDrill() {
  drillStack.value = []
  drilledDim.value = null
  fetchData()
}

function handleCtxDrill(targetCol: string) {
  drillInto(ctxMenu.dimCol, ctxMenu.rawKey, ctxMenu.valueLabel, targetCol)
}

function handleCtxCrossFilter() {
  emit('cross-filter', {
    sourceCardId: props.card.cardId,
    dimCol: ctxMenu.dimCol,
    value: ctxMenu.rawKey,
    label: ctxMenu.valueLabel
  })
}

function handleCtxDetail() {
  const q = props.card.query || {}
  const pms: Record<string, string> = {}
  const pmsLabels: Record<string, string> = {}
  for (const step of drillStack.value) {
    pms[step.dimCol] = step.value
    pmsLabels[step.dimCol] = step.valueLabel
  }
  pms[ctxMenu.dimCol] = ctxMenu.rawKey
  pmsLabels[ctxMenu.dimCol] = ctxMenu.valueLabel

  const effStart = props.startMonth !== undefined ? props.startMonth : (q.startMonth || '')
  const effEnd = props.endMonth !== undefined ? props.endMonth : (q.endMonth || '')
  emit('drill-detail', {
    title: `${props.card.title} — ${ctxMenu.valueLabel} 底层明细`,
    modelId: props.card.modelId,
    pms,
    pmsLabels,
    startMonth: effStart,
    endMonth: effEnd,
    dimFilters: mergeFilters(q.dimFilters)
  })
}

function onPivotCellDetail(cell: DataCell) {
  const q = props.card.query || {}
  const effStart = props.startMonth !== undefined ? props.startMonth : (q.startMonth || '')
  const effEnd = props.endMonth !== undefined ? props.endMonth : (q.endMonth || '')
  emit('drill-detail', {
    title: `${props.card.title} — 单元格底层明细`,
    modelId: props.card.modelId,
    pms: cell.pms || {},
    startMonth: effStart,
    endMonth: effEnd,
    dimFilters: mergeFilters(q.dimFilters)
  })
}

async function fetchData() {
  const seq = ++fetchSeq
  loading.value = true
  errorMsg.value = ''
  try {
    const q = props.card.query || {}
    const effStart = props.startMonth !== undefined ? props.startMonth : (q.startMonth || '')
    const effEnd = props.endMonth !== undefined ? props.endMonth : (q.endMonth || '')
    const effFilters = mergeFilters(q.dimFilters)

    if (props.card.viewType === 'kpi') {
      const trendDim = q.trendDim || 'ym'
      const res = await queryOlapChart({
        modelId: props.card.modelId,
        chartType: 'line',
        xDim: trendDim,
        seriesDim: 'none',
        kpi: q.kpi || 'amount',
        startMonth: effStart,
        endMonth: effEnd,
        dimFilters: effFilters
      })
      if (seq !== fetchSeq) return
      const chart = res.chart as Record<string, any>
      const rawPoints: number[] = ((chart?.series?.[0]?.data || []) as Array<number | null>)
        .map((v) => (v == null ? 0 : Number(v)))
      const xLabels: string[] = chart?.xAxis?.data || []

      const total = rawPoints.reduce((acc, v) => acc + v, 0)
      kpiDisplayVal.value = total.toLocaleString('zh-CN', { maximumFractionDigits: 2 })

      if (rawPoints.length >= 2 && rawPoints[rawPoints.length - 2] !== 0) {
        const prev = rawPoints[rawPoints.length - 2]
        const curr = rawPoints[rawPoints.length - 1]
        kpiMomPct.value = ((curr - prev) / Math.abs(prev)) * 100
      } else {
        kpiMomPct.value = null
      }

      await nextTick()
      if (sparkEl.value) {
        if (!sparkInstance) {
          sparkInstance = echarts.init(sparkEl.value)
          if (typeof ResizeObserver !== 'undefined') {
            resizeObserver = new ResizeObserver(() => sparkInstance?.resize())
            resizeObserver.observe(sparkEl.value)
          }
        }
        lastSparkPayload = { xLabels, rawPoints }
        applySparkOption()
      }
    } else if (props.card.viewType === 'chart') {
      if (modelDims.value.length === 0) {
        modelDims.value = await getModelDimensionsCached(props.card.modelId)
      }
      const effXDim = activeXDim.value
      const effSeriesDim = drillStack.value.length > 0 && q.seriesDim === effXDim ? 'none' : (q.seriesDim || 'none')

      const res = await queryOlapChart({
        modelId: props.card.modelId,
        chartType: q.chartType || 'line',
        xDim: effXDim,
        seriesDim: effSeriesDim,
        kpi: q.kpi || '',
        startMonth: effStart,
        endMonth: effEnd,
        dimFilters: effFilters
      })
      if (seq !== fetchSeq) return
      const chartOpt = res.chart as Record<string, any>
      lastChartXKeys = Array.isArray(chartOpt?.xAxis?.keys) ? chartOpt.xAxis.keys : []

      await nextTick()
      if (chartEl.value) {
        if (!chartInstance) {
          chartInstance = echarts.init(chartEl.value)
          chartInstance.on('click', (params: any) => {
            const pt = extractPoint(params)
            if (pt) {
              emit('cross-filter', {
                sourceCardId: props.card.cardId,
                dimCol: pt.dimCol,
                value: pt.rawKey,
                label: pt.label
              })
            }
          })
          chartInstance.on('dblclick', (params: any) => {
            const pt = extractPoint(params)
            if (!pt) return
            const { recommended } = resolveDrillTargets(
              pt.dimCol,
              drillStack.value.map((s) => s.dimCol),
              modelDims.value
            )
            if (recommended) {
              drillInto(pt.dimCol, pt.rawKey, pt.label, recommended.colName)
            }
          })
          chartInstance.on('contextmenu', (params: any) => {
            const ev = params.event?.event as MouseEvent | undefined
            if (ev) ev.preventDefault()
            const pt = extractPoint(params)
            if (!pt) return
            const { options } = resolveDrillTargets(
              pt.dimCol,
              drillStack.value.map((s) => s.dimCol),
              modelDims.value
            )
            ctxMenu.dimCol = pt.dimCol
            ctxMenu.dimLabel = getDimLabel(pt.dimCol, modelDims.value)
            ctxMenu.rawKey = pt.rawKey
            ctxMenu.valueLabel = pt.label
            ctxMenu.targets = options
            ctxMenu.x = ev ? ev.clientX : 200
            ctxMenu.y = ev ? ev.clientY : 200
            ctxMenu.visible = true
          })
          if (typeof ResizeObserver !== 'undefined') {
            resizeObserver = new ResizeObserver(() => chartInstance?.resize())
            resizeObserver.observe(chartEl.value)
          }
        }
        lastRawChartOpt = chartOpt
        chartInstance.setOption(decorateEChartsOption(chartOpt), true)
        chartInstance.resize()
      }
    } else {
      const res = await queryOlapTable({
        modelId: props.card.modelId,
        rows: q.rows || [],
        cols: q.cols || [],
        kpis: q.kpis || [],
        computes: q.computes || [],
        subtotal: Boolean(q.subtotal),
        rowSubtotals: Boolean(q.rowSubtotals),
        topN: q.topN ?? null,
        startMonth: effStart,
        endMonth: effEnd,
        dimFilters: effFilters,
        dimSorts: q.dimSorts || {}
      })
      if (seq !== fetchSeq) return
      tableResult.value = res.table
    }
  } catch (e: unknown) {
    if (seq !== fetchSeq) return
    errorMsg.value = (e as Error).message || '加载卡片数据失败'
  } finally {
    if (seq === fetchSeq) {
      loading.value = false
    }
  }
}

watch(
  () => props.card.cardId,
  () => {
    drillStack.value = []
    drilledDim.value = null
  }
)

watch(
  () => [props.refreshTick, props.card.cardId, props.crossFilter?.dimCol, props.crossFilter?.value, props.crossFilter?.sourceCardId],
  () => {
    fetchData()
  }
)

watch(
  () => [themeStyle.value, colorMode.value],
  () => {
    if (chartInstance && lastRawChartOpt) {
      chartInstance.setOption(decorateEChartsOption(lastRawChartOpt), true)
    }
    if (sparkInstance && lastSparkPayload) {
      applySparkOption()
    }
  }
)

watch(
  () => [props.card.span, props.card.w, props.card.h],
  async () => {
    await nextTick()
    chartInstance?.resize()
    sparkInstance?.resize()
  }
)

function handleResize() {
  chartInstance?.resize()
  sparkInstance?.resize()
}

onMounted(() => {
  window.addEventListener('resize', handleResize)
  fetchData()
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  resizeObserver?.disconnect()
  resizeObserver = null
  chartInstance?.dispose()
  chartInstance = null
  sparkInstance?.dispose()
  sparkInstance = null
})
</script>

<style scoped>
.card-body {
  width: 100%;
  height: 100%;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.card-spin,
.card-body :deep(.arco-spin),
.card-body :deep(.arco-spin-children) {
  width: 100%;
  height: 100%;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.chart-wrapper {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}

.drill-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 4px 8px;
  margin-bottom: 6px;
  border-radius: 6px;
  background: #f2f7ff;
  border: 1px solid #bedaff;
  font-size: 12px;
  flex-shrink: 0;
}

.drill-crumbs {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
}

.crumb-link {
  color: #165dff;
  cursor: pointer;
}

.crumb-link:hover {
  text-decoration: underline;
}

.crumb-sep {
  color: #86909c;
  margin-left: 3px;
}

.crumb-cur {
  font-weight: 600;
  color: #1d2129;
}

.kpi-visual {
  display: flex;
  flex-direction: column;
  gap: 6px;
  flex: 1;
  min-height: 0;
}

.kpi-main-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  flex-shrink: 0;
}

.kpi-big-num {
  font-size: 28px;
  font-weight: 700;
  color: #1d2129;
  line-height: 1.2;
}

.kpi-unit {
  font-size: 13px;
  font-weight: 500;
  color: var(--mini-muted);
  margin-left: 4px;
}

.kpi-trend-badge {
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
}

.trend-up {
  background: #e8ffea;
  color: #009a29;
}

.trend-down {
  background: #ffece8;
  color: #f53f3f;
}

.kpi-sparkline {
  width: 100%;
  flex: 1;
  min-height: 44px;
}

.chart-canvas {
  width: 100%;
  flex: 1;
  min-height: 120px;
  cursor: pointer;
}

.table-wrap {
  overflow: auto;
  flex: 1;
  min-height: 0;
}

.mini-olap-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}

.mini-olap-table th,
.mini-olap-table td {
  border: 1px solid var(--mini-border);
  padding: 6px 9px;
  white-space: nowrap;
}

.mini-olap-table th {
  background: #f7f8fa;
  font-weight: 600;
  text-align: center;
}

.mini-olap-table td.row-hdr {
  background: #fafbfc;
  font-weight: 500;
}

.mini-olap-table td.kpi-cell {
  text-align: right;
  cursor: pointer;
}

.mini-olap-table td.kpi-cell:hover {
  background: #fef9c3;
}

.mini-olap-table td.sum-cell {
  background: #e8f3ff;
  font-weight: 600;
}

.mini-olap-table td.group-sum-cell {
  background: #f2f7ff;
  font-weight: 600;
  color: #165dff;
}

.mini-olap-table td.cond-pos {
  color: #009a29;
  font-weight: 600;
}

.mini-olap-table td.cond-neg {
  color: #f53f3f;
  font-weight: 600;
}
</style>
