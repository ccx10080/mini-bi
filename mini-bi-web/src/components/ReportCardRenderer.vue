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

      <!-- 模式 2：ECharts 图表（支持点击触发看板交叉联动筛选） -->
      <div v-else-if="card.viewType === 'chart'" ref="chartEl" class="chart-canvas" />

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
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import type { DashboardCardConfig } from '@/api/dashboard'
import { queryOlapChart, queryOlapTable, type DataCell, type OlapTableResult } from '@/api/olap'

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
}>()

const loading = ref(false)
const errorMsg = ref('')
const tableResult = ref<OlapTableResult | null>(null)
const chartEl = ref<HTMLElement | null>(null)
const sparkEl = ref<HTMLElement | null>(null)

const kpiDisplayVal = ref('-')
const kpiMomPct = ref<number | null>(null)

let chartInstance: echarts.ECharts | null = null
let sparkInstance: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null
let fetchSeq = 0
let lastChartXKeys: string[] = []

const palette = ['#165DFF', '#3491FA', '#14C9C9', '#722ED1', '#F7BA1E']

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
  // 交叉联动仅过滤“非发起源”的其余卡片
  if (props.crossFilter && props.crossFilter.sourceCardId !== props.card.cardId) {
    merged[props.crossFilter.dimCol] = [props.crossFilter.value]
  }
  return merged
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
        sparkInstance.setOption({
          tooltip: { trigger: 'axis', confine: true },
          grid: { left: 2, right: 2, top: 8, bottom: 2 },
          xAxis: { type: 'category', show: false, data: xLabels },
          yAxis: { type: 'value', show: false },
          series: [
            {
              type: 'line',
              smooth: true,
              symbol: 'none',
              data: rawPoints,
              lineStyle: { color: '#165DFF', width: 2 },
              areaStyle: {
                color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
                  { offset: 0, color: 'rgba(22, 93, 255, 0.22)' },
                  { offset: 1, color: 'rgba(22, 93, 255, 0.01)' }
                ])
              }
            }
          ]
        }, true)
        sparkInstance.resize()
      }
    } else if (props.card.viewType === 'chart') {
      const res = await queryOlapChart({
        modelId: props.card.modelId,
        chartType: q.chartType || 'line',
        xDim: q.xDim || '',
        seriesDim: q.seriesDim || 'none',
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
            const dimCol = q.xDim
            if (!dimCol) return
            const label = String(params.name || '')
            const rawKey =
              params.data && typeof params.data === 'object' && params.data.key
                ? String(params.data.key)
                : (lastChartXKeys[params.dataIndex] || label)
            if (rawKey) {
              emit('cross-filter', {
                sourceCardId: props.card.cardId,
                dimCol,
                value: rawKey,
                label: label || rawKey
              })
            }
          })
          if (typeof ResizeObserver !== 'undefined') {
            resizeObserver = new ResizeObserver(() => chartInstance?.resize())
            resizeObserver.observe(chartEl.value)
          }
        }
        chartInstance.setOption({ color: palette, ...chartOpt }, true)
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
  () => [props.refreshTick, props.card.cardId, props.crossFilter?.dimCol, props.crossFilter?.value, props.crossFilter?.sourceCardId],
  () => {
    fetchData()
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
