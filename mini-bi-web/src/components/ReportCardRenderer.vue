<template>
  <div class="card-body">
    <a-spin :loading="loading" style="width: 100%; display: block">
      <a-alert v-if="errorMsg" type="warning" style="margin-bottom: 8px">{{ errorMsg }}</a-alert>

      <!-- 图表模式 -->
      <div v-if="card.viewType === 'chart'" ref="chartEl" class="chart-canvas" />

      <!-- 交叉表模式 -->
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
                  :class="{
                    'sum-cell': isGrandTotalRow(row),
                    'group-sum-cell': isGroupSubtotalRow(row)
                  }"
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

const props = defineProps<{
  card: DashboardCardConfig
  startMonth?: string
  endMonth?: string
  refreshTick: number
}>()

const loading = ref(false)
const errorMsg = ref('')
const tableResult = ref<OlapTableResult | null>(null)
const chartEl = ref<HTMLElement | null>(null)
let chartInstance: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null
let fetchSeq = 0

const palette = ['#165DFF', '#3491FA', '#14C9C9', '#722ED1', '#F7BA1E']

function isGrandTotalRow(row: DataCell[]) {
  return row.some((c) => c.isRow && c.nodeType === 'none' && c.level === 0)
}

function isGroupSubtotalRow(row: DataCell[]) {
  return row.some((c) => c.isRow && c.nodeType === 'none' && c.level > 0)
}

async function fetchData() {
  const seq = ++fetchSeq
  loading.value = true
  errorMsg.value = ''
  try {
    const q = props.card.query || {}
    const effStart = props.startMonth !== undefined ? props.startMonth : (q.startMonth || '')
    const effEnd = props.endMonth !== undefined ? props.endMonth : (q.endMonth || '')

    if (props.card.viewType === 'chart') {
      const res = await queryOlapChart({
        modelId: props.card.modelId,
        chartType: q.chartType || 'line',
        xDim: q.xDim || '',
        seriesDim: q.seriesDim || 'none',
        kpi: q.kpi || '',
        startMonth: effStart,
        endMonth: effEnd,
        dimFilters: q.dimFilters || {}
      })
      if (seq !== fetchSeq) return
      await nextTick()
      if (chartEl.value) {
        if (!chartInstance) {
          chartInstance = echarts.init(chartEl.value)
          if (typeof ResizeObserver !== 'undefined') {
            resizeObserver = new ResizeObserver(() => chartInstance?.resize())
            resizeObserver.observe(chartEl.value)
          }
        }
        chartInstance.setOption({ color: palette, ...res.chart }, true)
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
        dimFilters: q.dimFilters || {},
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
  () => [props.refreshTick, props.card.cardId],
  () => {
    fetchData()
  }
)

watch(
  () => props.card.span,
  async () => {
    await nextTick()
    chartInstance?.resize()
  }
)

function handleResize() {
  chartInstance?.resize()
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
})
</script>

<style scoped>
.card-body {
  width: 100%;
  min-height: 280px;
}

.chart-canvas {
  width: 100%;
  height: 300px;
}

.table-wrap {
  overflow: auto;
  max-height: 300px;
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
</style>
