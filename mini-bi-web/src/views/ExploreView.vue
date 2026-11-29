<template>
  <div class="explore-page">
    <!-- 顶部工作台工具条：模型切换 + 报表保存/打开/分享 + 行列互换 + 导出 CSV -->
    <div class="mini-card workbench-bar">
      <a-space wrap size="medium">
        <span class="bar-label">分析模型：</span>
        <a-select
          v-model="currentModelId"
          size="small"
          style="width: 240px"
          placeholder="选择语义模型"
          allow-search
          @change="onModelChange"
        >
          <a-option v-for="m in modelList" :key="m.dset_id" :value="m.dset_id">
            {{ m.dset_name }}
          </a-option>
        </a-select>
        <a-tag v-if="currentReportName" color="arcoblue" size="small" closable @close="clearLoadedReport">
          报表：{{ currentReportName }}
        </a-tag>
      </a-space>

      <a-space wrap>
        <a-button size="small" @click="swapRowsCols">行列互换</a-button>
        <a-button size="small" @click="openReportsModal">打开报表</a-button>
        <a-button v-if="!isViewer" size="small" @click="openSaveModal">
          {{ canEditReport || !currentReportId ? '保存报表' : '另存为我的报表' }}
        </a-button>
        <a-button v-if="!isViewer && currentReportId && canEditReport" size="small" @click="shareModalVisible = true">
          分享
        </a-button>
        <a-button size="small" :loading="exporting" @click="handleExportCsv">导出 CSV</a-button>
      </a-space>
    </div>

    <div class="explore-layout">
      <!-- 左侧动态配置卡（完全由当前所选语义模型驱动） -->
      <aside class="mini-card config-card">
        <div class="cfg-section">
          <div class="cfg-title">行维度（点击箭头调顺序 / 切排序）</div>
          <a-select
            v-model="state.rows"
            multiple
            size="small"
            placeholder="选择行维度"
            style="width: 100%; margin-bottom: 8px"
          >
            <a-option v-for="d in modelDimensions" :key="d.colName" :value="d.colName">
              {{ d.label }} ({{ d.colName }})
            </a-option>
          </a-select>
          <div v-if="state.rows.length > 0" class="pill-list">
            <div v-for="(col, idx) in state.rows" :key="col" class="order-pill">
              <span class="pill-name">{{ fieldLabel(col) }}</span>
              <a-space size="mini">
                <a-link class="pill-act" @click="toggleSort(col)">
                  {{ (state.dimSorts[col] || 'asc').toUpperCase() }}
                </a-link>
                <a-link v-if="idx > 0" class="pill-act" @click="moveItem(state.rows, idx, -1)">↑</a-link>
                <a-link v-if="idx < state.rows.length - 1" class="pill-act" @click="moveItem(state.rows, idx, 1)">↓</a-link>
              </a-space>
            </div>
          </div>
          <div class="sub-opts">
            <a-checkbox v-model="state.subtotal">总计</a-checkbox>
            <a-checkbox v-model="state.rowSubtotals" :disabled="state.rows.length < 2">行内小计</a-checkbox>
            <a-space size="mini">
              <span style="font-size: 12px; color: #86909c">Top</span>
              <a-input-number v-model="state.topN" size="mini" :min="1" :max="500" style="width: 62px" placeholder="全部" />
            </a-space>
          </div>
        </div>

        <div class="cfg-section">
          <div class="cfg-title">列维度</div>
          <a-select
            v-model="state.cols"
            multiple
            size="small"
            placeholder="选择列维度（可选）"
            style="width: 100%"
          >
            <a-option
              v-for="d in modelDimensions"
              :key="d.colName"
              :value="d.colName"
              :disabled="state.rows.includes(d.colName)"
            >
              {{ d.label }} ({{ d.colName }})
            </a-option>
          </a-select>
        </div>

        <div class="cfg-section">
          <div class="cfg-title">指标与衍生计算</div>
          <a-select
            v-model="state.kpis"
            multiple
            size="small"
            placeholder="选择指标"
            style="width: 100%; margin-bottom: 8px"
          >
            <a-option v-for="m in modelMetrics" :key="m.colName" :value="m.colName">
              {{ m.label }} ({{ m.aggre.toUpperCase() }})
            </a-option>
          </a-select>
          <div class="chip-grid">
            <a-checkbox-group v-model="state.computes">
              <a-checkbox v-for="c in computeOptions" :key="c.value" :value="c.value" class="chip-box">
                {{ c.label }}
              </a-checkbox>
            </a-checkbox-group>
          </div>
        </div>

        <div class="cfg-section">
          <div class="cfg-title">维度值筛选（动态查库枚举）</div>
          <a-select
            v-model="activeFilterDim"
            size="small"
            placeholder="选维度加载枚举值"
            style="width: 100%; margin-bottom: 6px"
            allow-clear
            @change="onFilterDimChange"
          >
            <a-option v-for="d in modelDimensions" :key="d.colName" :value="d.colName">
              {{ d.label }}
            </a-option>
          </a-select>
          <a-select
            v-if="activeFilterDim"
            v-model="state.dimFilters[activeFilterDim]"
            multiple
            allow-clear
            allow-search
            size="small"
            :loading="loadingEnumVals"
            placeholder="勾选要保留的值"
            style="width: 100%"
          >
            <a-option v-for="v in enumOptions" :key="v.value" :value="v.value">
              {{ v.label }}
            </a-option>
          </a-select>
        </div>

        <div v-if="hasTimeDimension" class="cfg-section">
          <div class="cfg-title">时间区间筛选</div>
          <div class="range-row">
            <a-input v-model="state.startMonth" size="small" placeholder="起如 202502" />
            <span class="range-sep">~</span>
            <a-input v-model="state.endMonth" size="small" placeholder="止如 202503" />
          </div>
        </div>

        <a-button type="primary" long :loading="loading" @click="runActive">
          执行查询
        </a-button>
      </aside>

      <!-- 右侧超宽数据画布 -->
      <section class="mini-card canvas-card">
        <a-tabs v-model:active-key="activeTab" @change="runActive">
          <a-tab-pane key="table" title="多维交叉表" />
          <a-tab-pane key="chart" title="多维图表" />
        </a-tabs>

        <div class="meta-bar">
          <a-space wrap size="small">
            <a-radio-group v-if="activeTab === 'table'" v-model="tableEngine" type="button" size="mini">
              <a-radio value="vtable">VTable 画布引擎 (原型)</a-radio>
              <a-radio value="native">原生 DOM 表格</a-radio>
            </a-radio-group>
            <span v-if="cacheStats" class="cache-text">
              Caffeine 缓存：命中={{ cacheStats.hitCount }} | 命中率={{ (cacheStats.hitRate * 100).toFixed(1) }}%
            </span>
          </a-space>
          <a-link v-if="lastSql" @click="showSql = !showSql">
            {{ showSql ? '隐藏 SQL' : '查看参数化 SQL' }}
          </a-link>
        </div>

        <a-alert v-if="errorMsg" type="warning" style="margin-bottom: 12px">{{ errorMsg }}</a-alert>

        <div v-show="activeTab === 'table'">
          <VTablePivotRenderer
            v-if="tableResult && tableEngine === 'vtable'"
            :table-result="tableResult"
            :row-dim-labels="state.rows.map((k) => fieldLabel(k))"
            @cell-click="openDetailModal"
          />
          <div v-else-if="tableResult" class="table-wrap">
            <table class="olap-table">
              <thead>
                <tr v-for="(hRow, rIdx) in tableResult.header" :key="rIdx">
                  <template v-if="rIdx === 0">
                    <th
                      v-if="state.rows.length === 0"
                      :rowspan="tableResult.header.length"
                      :colspan="tableResult.rowLevel"
                    >
                      维度
                    </th>
                    <th v-for="rk in state.rows" v-else :key="rk" :rowspan="tableResult.header.length">
                      {{ fieldLabel(rk) }}
                    </th>
                  </template>
                  <th
                    v-for="(cell, cIdx) in hRow"
                    :key="cIdx"
                    :colspan="cell.colSpan"
                    :rowspan="cell.rowSpan"
                  >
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
                      :class="{ 'sum-cell': cell.nodeType === 'none' && cell.level === 0, 'group-sum-cell': cell.nodeType === 'none' && cell.level > 0 }"
                      :rowspan="cell.rowSpan"
                      :colspan="cell.colSpan"
                    >
                      {{ cell.value }}
                    </td>
                    <td
                      v-else
                      class="kpi-cell tabular-nums"
                      :class="{ 'sum-cell': isGrandTotalRow(row), 'group-sum-cell': isGroupSubtotalRow(row) }"
                      title="点击穿透查询底层明细"
                      @click="openDetailModal(cell)"
                    >
                      {{ cell.value }}
                    </td>
                  </template>
                </tr>
              </tbody>
            </table>
          </div>
          <a-empty v-else description="选择维度和指标后点击「执行查询」" />
        </div>

        <div v-show="activeTab === 'chart'">
          <div class="chart-toolbar">
            <a-space wrap>
              <a-select v-model="chartState.chartType" size="small" style="width: 110px" @change="runChart">
                <a-option value="line">折线图</a-option>
                <a-option value="column">柱状图</a-option>
                <a-option value="pie">饼图</a-option>
              </a-select>
              <a-select v-model="chartState.xDim" size="small" style="width: 130px" placeholder="横轴/分类" @change="runChart">
                <a-option v-for="d in modelDimensions" :key="d.colName" :value="d.colName">{{ d.label }}</a-option>
              </a-select>
              <a-select v-model="chartState.seriesDim" size="small" style="width: 130px" placeholder="图例系列" @change="runChart">
                <a-option value="none">无图例</a-option>
                <a-option v-for="d in modelDimensions" :key="d.colName" :value="d.colName">{{ d.label }}</a-option>
              </a-select>
              <a-select v-model="chartState.kpi" size="small" style="width: 130px" placeholder="指标" @change="runChart">
                <a-option v-for="m in modelMetrics" :key="m.colName" :value="m.colName">{{ m.label }}</a-option>
              </a-select>
            </a-space>
          </div>
          <div ref="chartEl" class="chart-box" />
        </div>

        <pre v-if="showSql && lastSql" class="sql-preview">SQL: {{ lastSql }}&#10;Args: {{ JSON.stringify(lastArgs) }}</pre>
      </section>
    </div>

    <a-modal v-model:visible="detailVisible" title="单元格明细穿透" width="920px" :footer="false">
      <div class="detail-tags">
        <a-space wrap>
          <span style="font-size: 12px; color: #86909c">切片条件：</span>
          <a-tag v-for="(v, k) in detailPms" :key="k" color="arcoblue" size="small">
            {{ fieldLabel(String(k)) }} = {{ v }}
          </a-tag>
          <span style="font-size: 12px; color: #86909c">共 {{ detailTotal }} 条原始记录</span>
        </a-space>
      </div>
      <a-table
        :columns="detailColumns"
        :data="detailRows"
        :loading="detailLoading"
        :pagination="{
          current: detailPage,
          pageSize: 20,
          total: detailTotal,
          showTotal: true
        }"
        size="small"
        :scroll="{ x: 840, y: 380 }"
        @page-change="onDetailPageChange"
      />
      <pre v-if="detailSql" class="sql-preview" style="margin-top: 10px">{{ detailSql }}&#10;Args: {{ JSON.stringify(detailArgs) }}</pre>
    </a-modal>

    <a-modal v-model:visible="saveModalVisible" title="保存分析报表" ok-text="保存" @ok="handleSaveReport">
      <a-form :model="{ name: saveReportName }" layout="vertical">
        <a-form-item label="报表名称" required>
          <a-input v-model="saveReportName" placeholder="例如：华东重点城市月度同比分析" />
        </a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:visible="reportsModalVisible" title="已保存的分析报表" width="720px" :footer="false">
      <a-table :columns="reportCols" :data="savedReports" :pagination="false" size="small">
        <template #actions="{ record }">
          <a-space>
            <a-link @click="loadSavedReport(record.report_id)">打开</a-link>
            <a-popconfirm v-if="record.can_edit && !isViewer" content="确认删除该报表？" @ok="handleDeleteReport(record.report_id)">
              <a-link status="danger">删除</a-link>
            </a-popconfirm>
          </a-space>
        </template>
      </a-table>
    </a-modal>

    <ShareAssetModal
      v-model:visible="shareModalVisible"
      asset-type="REPORT"
      :asset-id="currentReportId"
      :asset-name="currentReportName"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import * as echarts from 'echarts'
import ShareAssetModal from '@/components/ShareAssetModal.vue'
import VTablePivotRenderer from '@/components/VTablePivotRenderer.vue'
import { getSavedUser } from '@/api/http'
import { getModel, listModels, type SemanticField, type SemanticModel } from '@/api/model'
import {
  deleteReport,
  exportOlapCsv,
  fetchCacheStats,
  fetchDimValues,
  getReport,
  listReports,
  queryOlapChart,
  queryOlapDetail,
  queryOlapTable,
  saveReport,
  type CacheStats,
  type DataCell,
  type OlapTableResult,
  type SavedReportSummary
} from '@/api/olap'

const route = useRoute()
const isViewer = computed(() => getSavedUser()?.role === 'VIEWER')

const modelList = ref<Array<Record<string, string>>>([])
const currentModelId = ref('')
const currentModel = ref<SemanticModel | null>(null)

const activeTab = ref<'table' | 'chart'>('table')
const tableEngine = ref<'vtable' | 'native'>('vtable')
const loading = ref(false)
const exporting = ref(false)
const errorMsg = ref('')
const showSql = ref(false)
const lastSql = ref('')
const lastArgs = ref<unknown[]>([])
const tableResult = ref<OlapTableResult | null>(null)
const cacheStats = ref<CacheStats | null>(null)

const activeFilterDim = ref('')
const loadingEnumVals = ref(false)
const enumOptions = ref<Array<{ value: string; label: string }>>([])

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailPms = ref<Record<string, string>>({})
const detailPage = ref(1)
const detailTotal = ref(0)
const detailColumns = ref<Array<{ title: string; dataIndex: string }>>([])
const detailRows = ref<Array<Record<string, unknown>>>([])
const detailSql = ref('')
const detailArgs = ref<unknown[]>([])

const currentReportId = ref('')
const currentReportName = ref('')
const canEditReport = ref(true)
const shareModalVisible = ref(false)
const saveModalVisible = ref(false)
const saveReportName = ref('')
const reportsModalVisible = ref(false)
const savedReports = ref<SavedReportSummary[]>([])

const chartEl = ref<HTMLElement | null>(null)
let chartInstance: echarts.ECharts | null = null

const computeOptions = [
  { label: '环比', value: 'hb' },
  { label: '同比', value: 'tb' },
  { label: '占比', value: 'zb' },
  { label: '排名', value: 'jxpm' },
  { label: '上期', value: 'sq' },
  { label: '同期', value: 'tq' },
  { label: '增减额', value: 'zje' },
  { label: '移动平均', value: 'ydpj' }
]

const reportCols = [
  { title: '报表名称', dataIndex: 'report_name' },
  { title: '所属模型', dataIndex: 'dset_id', width: 150 },
  { title: '创建人', dataIndex: 'owner_name', width: 110 },
  { title: '更新时间', dataIndex: 'updated_at', width: 170 },
  { title: '操作', slotName: 'actions', width: 120, align: 'center' as const }
]

const state = reactive({
  rows: [] as string[],
  cols: [] as string[],
  kpis: [] as string[],
  computes: [] as string[],
  subtotal: true,
  rowSubtotals: true,
  topN: undefined as number | undefined,
  startMonth: '',
  endMonth: '',
  dimFilters: {} as Record<string, string[]>,
  dimSorts: {} as Record<string, 'asc' | 'desc'>
})

const chartState = reactive({
  chartType: 'line' as 'line' | 'column' | 'pie',
  xDim: '',
  seriesDim: 'none',
  kpi: ''
})

const modelDimensions = computed<SemanticField[]>(() =>
  (currentModel.value?.fields || []).filter((f) => f.semanticType === 'dimension' && f.enabled !== false)
)

const modelMetrics = computed<SemanticField[]>(() =>
  (currentModel.value?.fields || []).filter((f) => f.semanticType === 'metric' && f.enabled !== false)
)

const hasTimeDimension = computed(() =>
  modelDimensions.value.some((d) => ['day', 'month', 'quarter', 'year'].includes(d.dimType))
)

function fieldLabel(colName: string) {
  const f = (currentModel.value?.fields || []).find((x) => x.colName === colName)
  return f ? f.label : colName
}

function isGrandTotalRow(row: DataCell[]) {
  return row.some((c) => c.isRow && c.nodeType === 'none' && c.level === 0)
}

function isGroupSubtotalRow(row: DataCell[]) {
  return row.some((c) => c.isRow && c.nodeType === 'none' && c.level > 0)
}

function moveItem(arr: string[], idx: number, delta: number) {
  const target = idx + delta
  if (target < 0 || target >= arr.length) return
  const tmp = arr[idx]
  arr[idx] = arr[target]
  arr[target] = tmp
}

function toggleSort(col: string) {
  state.dimSorts[col] = state.dimSorts[col] === 'desc' ? 'asc' : 'desc'
}

function swapRowsCols() {
  const oldRows = [...state.rows]
  state.rows = [...state.cols]
  state.cols = oldRows
  runActive()
}

async function initModels() {
  try {
    const res = await listModels()
    modelList.value = res.models
    const qReportId = route.query.reportId as string | undefined
    if (qReportId) {
      await loadSavedReport(qReportId)
      return
    }
    const qModelId = route.query.modelId as string | undefined
    const targetId = qModelId && modelList.value.some((m) => m.dset_id === qModelId)
      ? qModelId
      : modelList.value[0]?.dset_id || ''
    if (targetId) {
      currentModelId.value = targetId
      await loadModelAndDefaults(targetId, true, true)
    }
  } catch (e: unknown) {
    errorMsg.value = (e as Error).message
  }
}

async function onModelChange(val: unknown) {
  clearLoadedReport()
  await loadModelAndDefaults(String(val), true, true)
}

async function loadModelAndDefaults(modelId: string, resetSelections: boolean, autoRun = true) {
  const res = await getModel(modelId)
  currentModel.value = res.model
  activeFilterDim.value = ''
  enumOptions.value = []

  if (resetSelections) {
    const dims = modelDimensions.value
    const metrics = modelMetrics.value
    const timeDim = dims.find((d) => ['month', 'day', 'quarter', 'year'].includes(d.dimType))
    const nonTimeDims = dims.filter((d) => d !== timeDim)

    state.rows = nonTimeDims.slice(0, 2).map((d) => d.colName)
    state.cols = timeDim ? [timeDim.colName] : []
    state.kpis = metrics.slice(0, 1).map((m) => m.colName)
    state.computes = timeDim ? ['hb', 'tb', 'zb', 'jxpm'] : ['zb', 'jxpm']
    state.subtotal = true
    state.rowSubtotals = nonTimeDims.length >= 2
    state.topN = undefined
    state.startMonth = modelId === 'dset_sales_demo' ? '202502' : ''
    state.endMonth = modelId === 'dset_sales_demo' ? '202502' : ''
    state.dimFilters = {}
    state.dimSorts = {}

    chartState.xDim = timeDim ? timeDim.colName : dims[0]?.colName || ''
    chartState.seriesDim = nonTimeDims[0]?.colName || 'none'
    chartState.kpi = metrics[0]?.colName || ''
  }
  if (autoRun) {
    await runActive()
  }
}

async function onFilterDimChange(val: unknown) {
  const col = val ? String(val) : ''
  if (!col || !currentModelId.value) {
    enumOptions.value = []
    return
  }
  loadingEnumVals.value = true
  try {
    const res = await fetchDimValues(currentModelId.value, col)
    enumOptions.value = res.values
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    loadingEnumVals.value = false
  }
}

function buildTablePayload() {
  return {
    modelId: currentModelId.value,
    rows: state.rows,
    cols: state.cols,
    kpis: state.kpis,
    computes: state.computes,
    subtotal: state.subtotal,
    rowSubtotals: state.rowSubtotals,
    topN: state.topN ?? null,
    startMonth: state.startMonth,
    endMonth: state.endMonth,
    dimFilters: state.dimFilters,
    dimSorts: state.dimSorts
  }
}

async function refreshCache() {
  try {
    const res = await fetchCacheStats()
    cacheStats.value = res.stats
  } catch {
    cacheStats.value = null
  }
}

let querySeq = 0

async function runTable() {
  if (!currentModelId.value) return
  const seq = ++querySeq
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await queryOlapTable(buildTablePayload())
    if (seq !== querySeq) return
    tableResult.value = res.table
    lastSql.value = res.sql
    lastArgs.value = res.args
    await refreshCache()
  } catch (e: unknown) {
    if (seq !== querySeq) return
    errorMsg.value = (e as Error).message
  } finally {
    if (seq === querySeq) loading.value = false
  }
}

async function runChart() {
  if (!currentModelId.value) return
  const seq = ++querySeq
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await queryOlapChart({
      modelId: currentModelId.value,
      ...chartState,
      startMonth: state.startMonth,
      endMonth: state.endMonth,
      dimFilters: state.dimFilters
    })
    if (seq !== querySeq) return
    lastSql.value = res.sql
    lastArgs.value = res.args
    await nextTick()
    if (chartEl.value) {
      if (!chartInstance) chartInstance = echarts.init(chartEl.value)
      chartInstance.setOption({ color: ['#165DFF', '#3491FA', '#14C9C9', '#722ED1', '#F7BA1E'], ...res.chart }, true)
      chartInstance.resize()
    }
    await refreshCache()
  } catch (e: unknown) {
    if (seq !== querySeq) return
    errorMsg.value = (e as Error).message
  } finally {
    if (seq === querySeq) loading.value = false
  }
}

function runActive() {
  return activeTab.value === 'table' ? runTable() : runChart()
}

async function openDetailModal(cell: DataCell) {
  detailPms.value = cell.pms || {}
  detailPage.value = 1
  detailVisible.value = true
  await loadDetailPage(1)
}

async function onDetailPageChange(page: number) {
  detailPage.value = page
  await loadDetailPage(page)
}

async function loadDetailPage(page: number) {
  detailLoading.value = true
  try {
    const res = await queryOlapDetail({
      modelId: currentModelId.value,
      pms: detailPms.value,
      startMonth: state.startMonth,
      endMonth: state.endMonth,
      dimFilters: state.dimFilters,
      page,
      pageSize: 20
    })
    detailTotal.value = res.total
    detailColumns.value = res.columns.map((c) => ({ title: fieldLabel(c), dataIndex: c }))
    detailRows.value = res.rows
    detailSql.value = res.sql
    detailArgs.value = res.args
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    detailLoading.value = false
  }
}

async function handleExportCsv() {
  exporting.value = true
  try {
    const fname = (currentReportName.value || currentModel.value?.dset_name || 'mini-bi-export') + '.csv'
    await exportOlapCsv(buildTablePayload(), fname)
    Message.success('CSV 已导出')
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    exporting.value = false
  }
}

function openSaveModal() {
  saveReportName.value = currentReportName.value || (currentModel.value?.dset_name || '多维分析') + '报表'
  saveModalVisible.value = true
}

async function handleSaveReport() {
  if (!saveReportName.value.trim()) {
    Message.warning('请输入报表名称')
    return false
  }
  try {
    const targetId = canEditReport.value ? (currentReportId.value || undefined) : undefined
    const res = await saveReport({
      report_id: targetId,
      report_name: saveReportName.value.trim(),
      dset_id: currentModelId.value,
      query: {
        activeTab: activeTab.value,
        tableState: { ...state },
        chartState: { ...chartState }
      }
    })
    currentReportId.value = res.report.report_id
    currentReportName.value = res.report.report_name
    canEditReport.value = true
    saveModalVisible.value = false
    Message.success(targetId ? '分析报表已更新' : '已保存为我的分析报表')
  } catch (e: unknown) {
    Message.error((e as Error).message)
    return false
  }
}

async function openReportsModal() {
  try {
    const res = await listReports()
    savedReports.value = res.reports
    reportsModalVisible.value = true
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function loadSavedReport(reportId: string) {
  try {
    const res = await getReport(reportId)
    const r = res.report
    currentReportId.value = r.report_id
    currentReportName.value = r.report_name
    canEditReport.value = Boolean(r.can_edit)
    currentModelId.value = r.dset_id
    await loadModelAndDefaults(r.dset_id, false, false)

    const q = r.query as Record<string, any>
    if (q.tableState) Object.assign(state, q.tableState)
    if (q.chartState) Object.assign(chartState, q.chartState)
    activeTab.value = q.activeTab === 'chart' ? 'chart' : 'table'
    reportsModalVisible.value = false
    await runActive()
    Message.success(`已加载报表：${r.report_name}`)
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function handleDeleteReport(reportId: string) {
  try {
    await deleteReport(reportId)
    if (currentReportId.value === reportId) clearLoadedReport()
    const res = await listReports()
    savedReports.value = res.reports
    Message.success('报表已删除')
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

function clearLoadedReport() {
  currentReportId.value = ''
  currentReportName.value = ''
  canEditReport.value = true
}

function handleResize() {
  chartInstance?.resize()
}

onMounted(() => {
  window.addEventListener('resize', handleResize)
  initModels()
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  chartInstance?.dispose()
})
</script>

<style scoped>
.explore-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.workbench-bar {
  padding: 10px 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.bar-label {
  font-size: 13px;
  color: var(--mini-muted);
}

.explore-layout {
  display: grid;
  grid-template-columns: 280px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.config-card {
  padding: 16px;
}

.canvas-card {
  padding: 12px 20px 20px;
  min-height: 620px;
}

.cfg-section {
  margin-bottom: 15px;
}

.cfg-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--mini-muted);
  margin-bottom: 8px;
}

.pill-list {
  display: flex;
  flex-direction: column;
  gap: 5px;
  margin-bottom: 8px;
}

.order-pill {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: #e8f3ff;
  border: 1px solid #bedaff;
  border-radius: 4px;
  padding: 3px 8px;
  font-size: 12px;
  color: #165dff;
}

.pill-act {
  font-size: 11px !important;
}

.sub-opts {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 6px;
}

.chip-grid :deep(.arco-checkbox-group) {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.chip-box {
  margin: 0 !important;
  padding: 3px 8px;
  border: 1px solid #c9cdd4;
  border-radius: 4px;
  font-size: 12px;
}

.chip-box:has(:checked) {
  border-color: #165dff;
  background: #e8f3ff;
  color: #165dff;
}

.range-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.range-sep {
  color: var(--mini-muted);
}

.meta-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
  font-size: 12px;
  color: var(--mini-muted);
}

.table-wrap {
  overflow-x: auto;
}

.olap-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.olap-table th,
.olap-table td {
  border: 1px solid var(--mini-border);
  padding: 8px 12px;
  white-space: nowrap;
}

.olap-table th {
  background: #f7f8fa;
  font-weight: 600;
  text-align: center;
}

.olap-table td.row-hdr {
  background: #fafbfc;
  font-weight: 500;
}

.olap-table td.kpi-cell {
  text-align: right;
  cursor: pointer;
}

.olap-table td.kpi-cell:hover {
  background: #fef9c3;
}

.olap-table td.sum-cell {
  background: #e8f3ff;
  font-weight: 600;
}

.olap-table td.group-sum-cell {
  background: #f2f7ff;
  font-weight: 600;
  color: #165dff;
}

.chart-toolbar {
  margin-bottom: 12px;
}

.chart-box {
  width: 100%;
  height: 440px;
}

.sql-preview {
  margin-top: 14px;
  padding: 12px;
  border-radius: 6px;
  background: #1d2129;
  color: #e5e6eb;
  font-size: 12px;
  overflow-x: auto;
}

.detail-tags {
  margin-bottom: 12px;
}
</style>
