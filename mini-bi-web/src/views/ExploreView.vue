<template>
  <div class="explore-page">
    <!-- 顶部极简工具栏：模型选择 + 当前报表 + 自动查询开关 + 报表操作 -->
    <div class="mini-card top-bar">
      <a-space wrap size="medium">
        <span class="bar-label">分析模型</span>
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
          {{ currentReportName }}
        </a-tag>
      </a-space>

      <a-space wrap size="small">
        <a-checkbox v-model="autoQuery" style="font-size: 12px">即时自动查询</a-checkbox>
        <a-button type="primary" size="small" :loading="loading" @click="runActive">刷新</a-button>
        <a-button size="small" @click="openReportsModal">打开报表</a-button>
        <a-button v-if="!isViewer" size="small" @click="openSaveModal">
          {{ canEditReport || !currentReportId ? '保存' : '另存为' }}
        </a-button>
        <a-button v-if="!isViewer && currentReportId && canEditReport" size="small" @click="shareModalVisible = true">
          分享
        </a-button>
        <a-button size="small" :loading="exporting" @click="handleExportCsv">导出 CSV</a-button>
      </a-space>
    </div>

    <div class="explore-workspace">
      <!-- 左侧：现代化字段面板（支持拖拽与点击快捷加入行/列/指标/筛选） -->
      <aside class="mini-card field-panel">
        <a-input-search
          v-model="fieldSearch"
          size="small"
          placeholder="搜索维度或指标..."
          allow-clear
          style="margin-bottom: 12px"
        />

        <div class="field-group">
          <div class="group-title">
            <span class="dot dim-dot" />
            <span>维度 ({{ filteredDimensions.length }})</span>
          </div>
          <div class="field-list">
            <div
              v-for="d in filteredDimensions"
              :key="d.colName"
              class="field-item dim-item"
              :class="{ 'is-active': state.rows.includes(d.colName) || state.cols.includes(d.colName) }"
              draggable="true"
              @dragstart="onDragStart('dim', d.colName)"
              @click="toggleRowDim(d.colName)"
            >
              <span class="field-name" :title="`${d.label} (${d.colName})`">{{ d.label }}</span>
              <span class="field-acts" @click.stop>
                <button class="mini-act" title="加入行维度" @click="addToShelf('rows', d.colName)">行</button>
                <button class="mini-act" title="加入列维度" @click="addToShelf('cols', d.colName)">列</button>
                <button class="mini-act" title="添加筛选" @click="openDimFilterPopover(d.colName)">筛</button>
              </span>
            </div>
          </div>
        </div>

        <div class="field-group">
          <div class="group-title">
            <span class="dot metric-dot" />
            <span>指标 ({{ filteredMetrics.length }})</span>
          </div>
          <div class="field-list">
            <div
              v-for="m in filteredMetrics"
              :key="m.colName"
              class="field-item metric-item"
              :class="{ 'is-active': state.kpis.includes(m.colName) }"
              draggable="true"
              @dragstart="onDragStart('metric', m.colName)"
              @click="toggleMetric(m.colName)"
            >
              <span class="field-name" :title="`${m.label} (${m.aggre.toUpperCase()})`">
                {{ m.label }}
              </span>
              <span class="agg-tag">{{ (m.aggre || 'sum').toUpperCase() }}</span>
            </div>
          </div>
        </div>
      </aside>

      <!-- 右侧：顶部横向拖拽槽位 + 超宽结果画布 -->
      <section class="canvas-col">
        <!-- 横向槽位条（行 / 列 / 指标 / 筛选，支持拖放） -->
        <div class="mini-card shelves-card">
          <!-- 行维度槽位 -->
          <div
            class="shelf-row"
            :class="{ 'drop-over': dropTarget === 'rows' }"
            @dragover.prevent="dropTarget = 'rows'"
            @dragleave="dropTarget = ''"
            @drop.prevent="onDrop('rows')"
          >
            <span class="shelf-label">行维度</span>
            <div class="shelf-pills">
              <span v-if="state.rows.length === 0" class="shelf-placeholder">点击或拖拽左侧维度到此处</span>
              <span v-for="(col, idx) in state.rows" :key="col" class="shelf-pill dim-pill">
                <span>{{ fieldLabel(col) }}</span>
                <button class="pill-btn" title="切换升/降序" @click="toggleSort(col)">
                  {{ state.dimSorts[col] === 'desc' ? '↓' : '↑' }}
                </button>
                <button v-if="idx > 0" class="pill-btn" title="左移" @click="moveItem(state.rows, idx, -1)">‹</button>
                <button v-if="idx < state.rows.length - 1" class="pill-btn" title="右移" @click="moveItem(state.rows, idx, 1)">›</button>
                <button class="pill-btn close" @click="removeFromShelf('rows', col)">×</button>
              </span>
            </div>
            <div class="shelf-extras">
              <a-checkbox v-model="state.subtotal" style="font-size: 12px">总计</a-checkbox>
              <a-checkbox v-model="state.rowSubtotals" :disabled="state.rows.length < 2" style="font-size: 12px">小计</a-checkbox>
              <a-input-number v-model="state.topN" size="mini" :min="1" :max="500" style="width: 68px" placeholder="Top" />
            </div>
          </div>

          <!-- 列维度槽位 -->
          <div
            class="shelf-row"
            :class="{ 'drop-over': dropTarget === 'cols' }"
            @dragover.prevent="dropTarget = 'cols'"
            @dragleave="dropTarget = ''"
            @drop.prevent="onDrop('cols')"
          >
            <span class="shelf-label">列维度</span>
            <div class="shelf-pills">
              <span v-if="state.cols.length === 0" class="shelf-placeholder">拖拽维度到此处展开为多级列头（可选）</span>
              <span v-for="(col, idx) in state.cols" :key="col" class="shelf-pill dim-pill">
                <span>{{ fieldLabel(col) }}</span>
                <button class="pill-btn" title="切换升/降序" @click="toggleSort(col)">
                  {{ state.dimSorts[col] === 'desc' ? '↓' : '↑' }}
                </button>
                <button v-if="idx > 0" class="pill-btn" @click="moveItem(state.cols, idx, -1)">‹</button>
                <button v-if="idx < state.cols.length - 1" class="pill-btn" @click="moveItem(state.cols, idx, 1)">›</button>
                <button class="pill-btn close" @click="removeFromShelf('cols', col)">×</button>
              </span>
            </div>
            <div class="shelf-extras">
              <a-button size="mini" type="text" @click="swapRowsCols">⇄ 行列互换</a-button>
            </div>
          </div>

          <!-- 指标与衍生计算槽位 -->
          <div
            class="shelf-row"
            :class="{ 'drop-over': dropTarget === 'kpis' }"
            @dragover.prevent="dropTarget = 'kpis'"
            @dragleave="dropTarget = ''"
            @drop.prevent="onDrop('kpis')"
          >
            <span class="shelf-label">指标</span>
            <div class="shelf-pills">
              <span v-if="state.kpis.length === 0" class="shelf-placeholder">点击或拖拽左侧绿色指标到此处</span>
              <span v-for="col in state.kpis" :key="col" class="shelf-pill metric-pill">
                <span>{{ fieldLabel(col) }}</span>
                <button class="pill-btn close" @click="removeFromShelf('kpis', col)">×</button>
              </span>
            </div>
            <div class="shelf-extras">
              <a-popover trigger="click" position="br">
                <a-button size="mini" type="outline">
                  衍生计算 {{ state.computes.length > 0 ? `(${state.computes.length})` : '' }}
                </a-button>
                <template #content>
                  <div style="width: 240px">
                    <a-checkbox-group v-model="state.computes" class="compute-pop-grid">
                      <a-checkbox v-for="c in computeOptions" :key="c.value" :value="c.value">
                        {{ c.label }}
                      </a-checkbox>
                    </a-checkbox-group>
                  </div>
                </template>
              </a-popover>
            </div>
          </div>

          <!-- 筛选与时间快捷条 -->
          <div class="shelf-row filter-shelf">
            <span class="shelf-label">筛选</span>
            <div class="shelf-pills">
              <template v-if="hasTimeDimension">
                <a-space size="mini" wrap>
                  <a-button
                    v-for="p in timePresets"
                    :key="p.label"
                    size="mini"
                    :type="state.startMonth === p.start && state.endMonth === p.end ? 'primary' : 'secondary'"
                    @click="applyTimePreset(p.start, p.end)"
                  >
                    {{ p.label }}
                  </a-button>
                  <a-input v-model="state.startMonth" size="mini" style="width: 78px" placeholder="起" />
                  <span style="color: #86909c">~</span>
                  <a-input v-model="state.endMonth" size="mini" style="width: 78px" placeholder="止" />
                </a-space>
              </template>

              <template v-for="(vals, dimKey) in state.dimFilters" :key="dimKey">
                <a-tag
                  v-if="vals && vals.length > 0"
                  color="orangered"
                  size="small"
                  closable
                  @close="clearDimFilter(String(dimKey))"
                >
                  {{ fieldLabel(String(dimKey)) }}: {{ vals.join(', ') }}
                </a-tag>
              </template>
            </div>
          </div>
        </div>

        <!-- 数据画布卡 -->
        <div class="mini-card canvas-card">
          <div class="canvas-header">
            <a-space wrap size="small">
              <a-radio-group v-model="viewMode" type="button" size="small" @change="onViewModeChange">
                <a-radio value="table">多维交叉表</a-radio>
                <a-radio value="line">折线图</a-radio>
                <a-radio value="column">柱状图</a-radio>
                <a-radio value="pie">饼图</a-radio>
              </a-radio-group>

              <a-radio-group v-if="viewMode === 'table'" v-model="tableEngine" type="button" size="mini">
                <a-radio value="vtable">VTable 画布</a-radio>
                <a-radio value="native">原生表格</a-radio>
              </a-radio-group>

              <!-- Power BI 风格一键表计算（视觉计算快捷栏） -->
              <div v-if="viewMode === 'table'" class="quick-calc-bar">
                <span class="quick-calc-lbl">一键表计算</span>
                <button
                  v-for="qc in quickTableCalcs"
                  :key="qc.value"
                  type="button"
                  class="quick-calc-pill"
                  :class="{ 'is-on': state.computes.includes(qc.value) }"
                  @click="toggleQuickCompute(qc.value)"
                >
                  {{ qc.label }}
                </button>
              </div>

              <template v-else>
                <a-select v-model="chartState.xDim" size="mini" style="width: 118px" placeholder="横轴" @change="onManualChartDimChange">
                  <a-option v-for="d in modelDimensions" :key="d.colName" :value="d.colName">{{ d.label }}</a-option>
                </a-select>
                <a-select v-model="chartState.seriesDim" size="mini" style="width: 118px" placeholder="图例" @change="runChart">
                  <a-option value="none">无图例</a-option>
                  <a-option v-for="d in modelDimensions" :key="d.colName" :value="d.colName">{{ d.label }}</a-option>
                </a-select>
                <a-select v-model="chartState.kpi" size="mini" style="width: 118px" placeholder="指标" @change="runChart">
                  <a-option v-for="m in modelMetrics" :key="m.colName" :value="m.colName">{{ m.label }}</a-option>
                </a-select>
              </template>
            </a-space>

            <a-space size="small">
              <span v-if="cacheStats" class="cache-text">
                缓存命中率 {{ (cacheStats.hitRate * 100).toFixed(0) }}%
              </span>
              <a-link v-if="lastSql" style="font-size: 12px" @click="showSql = !showSql">
                {{ showSql ? '隐藏 SQL' : 'SQL' }}
              </a-link>
            </a-space>
          </div>

          <a-alert v-if="errorMsg" type="warning" style="margin-bottom: 12px">{{ errorMsg }}</a-alert>

          <a-spin :loading="loading" style="width: 100%; display: block">
            <!-- 交叉表 -->
            <div v-show="viewMode === 'table'">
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
              <a-empty v-else description="点击或拖拽左侧维度与指标即可即时分析" />
            </div>

            <!-- 图表（支持双击层级下钻与右键查看底层明细） -->
            <div v-show="viewMode !== 'table'">
              <div v-if="chartDrillStack.length > 0" class="drill-bar">
                <div class="drill-crumbs">
                  <span v-for="(step, i) in chartDrillStack" :key="`${step.dimCol}-${i}`">
                    <a class="crumb-link" @click="drillExploreBackTo(i)">{{ step.dimLabel }}: {{ step.valueLabel }}</a>
                    <span class="crumb-sep">›</span>
                  </span>
                  <span class="crumb-cur">{{ fieldLabel(activeChartXDim) }}</span>
                </div>
                <a-space size="mini">
                  <a-button size="mini" type="text" @click="drillExploreUp">↑ 上一层</a-button>
                  <a-button size="mini" type="text" @click="resetExploreDrill">↺ 重置层级</a-button>
                </a-space>
              </div>
              <div ref="chartEl" class="chart-box" @contextmenu.prevent />
              <div class="chart-drill-hint">
                提示：双击图表数据点可按层级下钻，右键可指定下钻维度或打开底层明细抽屉。
              </div>
            </div>
          </a-spin>

          <pre v-if="showSql && lastSql" class="sql-preview">SQL: {{ lastSql }}&#10;Args: {{ JSON.stringify(lastArgs) }}</pre>
        </div>
      </section>
    </div>

    <!-- 弹窗：维度值筛选 -->
    <a-modal
      v-model:visible="dimFilterModalVisible"
      :title="`维度值筛选 — ${fieldLabel(activeFilterDim)}`"
      ok-text="应用筛选"
      @ok="applyDimFilterModal"
    >
      <a-spin :loading="loadingEnumVals" style="width: 100%; display: block">
        <a-select
          v-model="tempFilterVals"
          multiple
          allow-clear
          allow-search
          placeholder="勾选要保留的维度值（留空表示不限制）"
          style="width: 100%"
        >
          <a-option v-for="v in enumOptions" :key="v.value" :value="v.value">
            {{ v.label }} ({{ v.value }})
          </a-option>
        </a-select>
      </a-spin>
    </a-modal>

    <!-- 抽屉：单元格 / 图表底层明细钻取（Drillthrough） -->
    <DetailDrillDrawer v-model:visible="detailVisible" :request="detailReq" />

    <!-- 右键菜单：图表下钻与查看底层明细 -->
    <ChartContextMenu
      :visible="exploreCtxMenu.visible"
      :x="exploreCtxMenu.x"
      :y="exploreCtxMenu.y"
      :dim-label="exploreCtxMenu.dimLabel"
      :value-label="exploreCtxMenu.valueLabel"
      :targets="exploreCtxMenu.targets"
      :show-cross-filter="false"
      @close="exploreCtxMenu.visible = false"
      @drill="handleExploreCtxDrill"
      @detail="handleExploreCtxDetail"
    />

    <!-- 弹窗：保存报表 -->
    <a-modal v-model:visible="saveModalVisible" title="保存分析报表" ok-text="保存" @ok="handleSaveReport">
      <a-form :model="{ name: saveReportName }" layout="vertical">
        <a-form-item label="报表名称" required>
          <a-input v-model="saveReportName" placeholder="例如：华东重点城市月度同比分析" />
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 右侧抽屉：打开已保存报表 -->
    <a-drawer v-model:visible="reportsModalVisible" title="已保存的分析报表" :width="520" :footer="false">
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
    </a-drawer>

    <ShareAssetModal
      v-model:visible="shareModalVisible"
      asset-type="REPORT"
      :asset-id="currentReportId"
      :asset-name="currentReportName"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import * as echarts from 'echarts'
import ChartContextMenu from '@/components/ChartContextMenu.vue'
import DetailDrillDrawer, { type DrillDetailRequest } from '@/components/DetailDrillDrawer.vue'
import ShareAssetModal from '@/components/ShareAssetModal.vue'
import VTablePivotRenderer from '@/components/VTablePivotRenderer.vue'
import { getSavedUser } from '@/api/http'
import { decorateEChartsOption, useTheme } from '@/composables/useTheme'
import { getModel, listModels, type SemanticField, type SemanticModel } from '@/api/model'
import { resolveDrillTargets, type DrillStep, type DrillTargetOption } from '@/utils/drillHierarchy'
import {
  deleteReport,
  exportOlapCsv,
  fetchCacheStats,
  fetchDimValues,
  getReport,
  listReports,
  queryOlapChart,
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
const fieldSearch = ref('')

const viewMode = ref<'table' | 'line' | 'column' | 'pie'>('table')
const tableEngine = ref<'vtable' | 'native'>('vtable')
const autoQuery = ref(true)
const loading = ref(false)
const exporting = ref(false)
const errorMsg = ref('')
const showSql = ref(false)
const lastSql = ref('')
const lastArgs = ref<unknown[]>([])
const tableResult = ref<OlapTableResult | null>(null)
const cacheStats = ref<CacheStats | null>(null)

// 拖拽状态
const draggingItem = ref<{ kind: 'dim' | 'metric'; colName: string } | null>(null)
const dropTarget = ref<'' | 'rows' | 'cols' | 'kpis'>('')

// 维度筛选弹窗
const dimFilterModalVisible = ref(false)
const activeFilterDim = ref('')
const loadingEnumVals = ref(false)
const enumOptions = ref<Array<{ value: string; label: string }>>([])
const tempFilterVals = ref<string[]>([])

// 明细抽屉穿透
const detailVisible = ref(false)
const detailReq = ref<DrillDetailRequest | null>(null)

// 图表层级下钻与右键菜单
const chartDrillStack = ref<DrillStep[]>([])
const chartDrilledDim = ref<string | null>(null)
const exploreCtxMenu = reactive({
  visible: false,
  x: 0,
  y: 0,
  dimCol: '',
  dimLabel: '',
  rawKey: '',
  valueLabel: '',
  targets: [] as DrillTargetOption[]
})

// 报表保存与分享
const currentReportId = ref('')
const currentReportName = ref('')
const canEditReport = ref(true)
const shareModalVisible = ref(false)
const saveModalVisible = ref(false)
const saveReportName = ref('')
const reportsModalVisible = ref(false)
const savedReports = ref<SavedReportSummary[]>([])

const { themeStyle, colorMode } = useTheme()
const chartEl = ref<HTMLElement | null>(null)
let chartInstance: echarts.ECharts | null = null
let lastExploreChartXKeys: string[] = []
let lastExploreRawChartOpt: Record<string, any> | null = null
let debounceTimer: ReturnType<typeof setTimeout> | null = null
let suppressAutoWatch = false

const timePresets = [
  { label: '2025-02', start: '202502', end: '202502' },
  { label: '2025 Q1', start: '202501', end: '202503' },
  { label: '2025 上半年', start: '202501', end: '202506' },
  { label: '全部', start: '', end: '' }
]

const quickTableCalcs = [
  { label: '占总计%', value: 'zb' },
  { label: '占父级%', value: 'fzzb' },
  { label: '累计求和', value: 'ljqh' },
  { label: '排名', value: 'jxpm' }
]

const computeOptions = [
  { label: '占总计%', value: 'zb' },
  { label: '占父级%', value: 'fzzb' },
  { label: '累计求和', value: 'ljqh' },
  { label: '降序排名', value: 'jxpm' },
  { label: '升序排名', value: 'sxpm' },
  { label: '环比', value: 'hb' },
  { label: '同比', value: 'tb' },
  { label: '上期', value: 'sq' },
  { label: '同期', value: 'tq' },
  { label: '增减额', value: 'zje' },
  { label: '移动平均', value: 'ydpj' }
]

function toggleQuickCompute(code: string) {
  if (state.computes.includes(code)) {
    state.computes = state.computes.filter((c) => c !== code)
  } else {
    state.computes = [...state.computes, code]
  }
}

const reportCols = [
  { title: '报表名称', dataIndex: 'report_name' },
  { title: '创建人', dataIndex: 'owner_name', width: 95 },
  { title: '操作', slotName: 'actions', width: 110, align: 'center' as const }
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

const filteredDimensions = computed(() => {
  const kw = fieldSearch.value.trim().toLowerCase()
  if (!kw) return modelDimensions.value
  return modelDimensions.value.filter((d) => d.label.toLowerCase().includes(kw) || d.colName.toLowerCase().includes(kw))
})

const filteredMetrics = computed(() => {
  const kw = fieldSearch.value.trim().toLowerCase()
  if (!kw) return modelMetrics.value
  return modelMetrics.value.filter((m) => m.label.toLowerCase().includes(kw) || m.colName.toLowerCase().includes(kw))
})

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

// 拖拽与点击槽位操作
function onDragStart(kind: 'dim' | 'metric', colName: string) {
  draggingItem.value = { kind, colName }
}

function onDrop(target: 'rows' | 'cols' | 'kpis') {
  dropTarget.value = ''
  if (!draggingItem.value) return
  const { kind, colName } = draggingItem.value
  draggingItem.value = null
  if (target === 'kpis' && kind === 'metric') {
    addToShelf('kpis', colName)
  } else if ((target === 'rows' || target === 'cols') && kind === 'dim') {
    addToShelf(target, colName)
  }
}

function addToShelf(target: 'rows' | 'cols' | 'kpis', colName: string) {
  if (target === 'rows') {
    state.cols = state.cols.filter((c) => c !== colName)
    if (!state.rows.includes(colName)) state.rows.push(colName)
  } else if (target === 'cols') {
    state.rows = state.rows.filter((c) => c !== colName)
    if (!state.cols.includes(colName)) state.cols.push(colName)
  } else {
    if (!state.kpis.includes(colName)) state.kpis.push(colName)
  }
}

function removeFromShelf(target: 'rows' | 'cols' | 'kpis', colName: string) {
  state[target] = state[target].filter((c) => c !== colName)
}

function toggleRowDim(colName: string) {
  if (state.rows.includes(colName)) {
    removeFromShelf('rows', colName)
  } else {
    addToShelf('rows', colName)
  }
}

function toggleMetric(colName: string) {
  if (state.kpis.includes(colName)) {
    if (state.kpis.length > 1) removeFromShelf('kpis', colName)
  } else {
    addToShelf('kpis', colName)
  }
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
}

function applyTimePreset(start: string, end: string) {
  state.startMonth = start
  state.endMonth = end
}

async function openDimFilterPopover(colName: string) {
  activeFilterDim.value = colName
  tempFilterVals.value = [...(state.dimFilters[colName] || [])]
  dimFilterModalVisible.value = true
  loadingEnumVals.value = true
  try {
    const res = await fetchDimValues(currentModelId.value, colName)
    enumOptions.value = res.values
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    loadingEnumVals.value = false
  }
}

function applyDimFilterModal() {
  if (tempFilterVals.value.length > 0) {
    state.dimFilters[activeFilterDim.value] = [...tempFilterVals.value]
  } else {
    delete state.dimFilters[activeFilterDim.value]
  }
  dimFilterModalVisible.value = false
}

function clearDimFilter(colName: string) {
  delete state.dimFilters[colName]
}

function onViewModeChange(val: unknown) {
  const m = String(val) as 'table' | 'line' | 'column' | 'pie'
  if (m !== 'table') {
    chartState.chartType = m
    if (!chartState.xDim) chartState.xDim = state.cols[0] || state.rows[0] || modelDimensions.value[0]?.colName || ''
    if (!chartState.kpi) chartState.kpi = state.kpis[0] || modelMetrics.value[0]?.colName || ''
  }
  runActive()
}

// 220ms 防抖自动查询：拖拽、点选、排序、小计与时间预设均实时响应
watch(
  () => ({
    rows: [...state.rows],
    cols: [...state.cols],
    kpis: [...state.kpis],
    computes: [...state.computes],
    subtotal: state.subtotal,
    rowSubtotals: state.rowSubtotals,
    topN: state.topN,
    startMonth: state.startMonth,
    endMonth: state.endMonth,
    dimFilters: JSON.stringify(state.dimFilters),
    dimSorts: JSON.stringify(state.dimSorts)
  }),
  () => {
    if (suppressAutoWatch || !autoQuery.value || !currentModelId.value) return
    if (debounceTimer) clearTimeout(debounceTimer)
    debounceTimer = setTimeout(() => {
      runActive()
    }, 220)
  }
)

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
  suppressAutoWatch = true
  try {
    const res = await getModel(modelId)
    currentModel.value = res.model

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
  } finally {
    await nextTick()
    suppressAutoWatch = false
  }
  if (autoRun) {
    await runActive()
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

const activeChartXDim = computed(() => chartDrilledDim.value || chartState.xDim)

function onManualChartDimChange() {
  chartDrillStack.value = []
  chartDrilledDim.value = null
  runChart()
}

function extractExplorePoint(params: any): { dimCol: string; rawKey: string; label: string } | null {
  const dimCol = activeChartXDim.value
  if (!dimCol) return null
  const label = String(params.name || '')
  const rawKey =
    params.data && typeof params.data === 'object' && params.data.key
      ? String(params.data.key)
      : (lastExploreChartXKeys[params.dataIndex] || label)
  if (!rawKey) return null
  return { dimCol, rawKey, label: label || rawKey }
}

function drillExploreInto(dimCol: string, rawKey: string, valueLabel: string, targetCol: string) {
  chartDrillStack.value.push({
    dimCol,
    dimLabel: fieldLabel(dimCol),
    value: rawKey,
    valueLabel
  })
  chartDrilledDim.value = targetCol
  runChart()
}

function drillExploreUp() {
  if (chartDrillStack.value.length === 0) return
  const last = chartDrillStack.value.pop()!
  chartDrilledDim.value = chartDrillStack.value.length === 0 ? null : last.dimCol
  runChart()
}

function drillExploreBackTo(index: number) {
  const target = chartDrillStack.value[index]
  if (!target) return
  chartDrillStack.value = chartDrillStack.value.slice(0, index)
  chartDrilledDim.value = index === 0 ? null : target.dimCol
  runChart()
}

function resetExploreDrill() {
  chartDrillStack.value = []
  chartDrilledDim.value = null
  runChart()
}

function handleExploreCtxDrill(targetCol: string) {
  drillExploreInto(exploreCtxMenu.dimCol, exploreCtxMenu.rawKey, exploreCtxMenu.valueLabel, targetCol)
}

function handleExploreCtxDetail() {
  const pms: Record<string, string> = {}
  const pmsLabels: Record<string, string> = {}
  for (const step of chartDrillStack.value) {
    pms[step.dimCol] = step.value
    pmsLabels[step.dimCol] = step.valueLabel
  }
  pms[exploreCtxMenu.dimCol] = exploreCtxMenu.rawKey
  pmsLabels[exploreCtxMenu.dimCol] = exploreCtxMenu.valueLabel

  detailReq.value = {
    title: `${exploreCtxMenu.dimLabel}：${exploreCtxMenu.valueLabel} 底层明细`,
    modelId: currentModelId.value,
    pms,
    pmsLabels,
    startMonth: state.startMonth,
    endMonth: state.endMonth,
    dimFilters: state.dimFilters
  }
  detailVisible.value = true
}

async function runChart() {
  if (!currentModelId.value) return
  const seq = ++querySeq
  loading.value = true
  errorMsg.value = ''
  try {
    const mergedFilters: Record<string, string[]> = { ...state.dimFilters }
    for (const step of chartDrillStack.value) {
      mergedFilters[step.dimCol] = [step.value]
    }
    const effXDim = activeChartXDim.value
    const effSeriesDim = chartDrillStack.value.length > 0 && chartState.seriesDim === effXDim ? 'none' : chartState.seriesDim

    const res = await queryOlapChart({
      modelId: currentModelId.value,
      chartType: chartState.chartType,
      xDim: effXDim,
      seriesDim: effSeriesDim,
      kpi: chartState.kpi,
      startMonth: state.startMonth,
      endMonth: state.endMonth,
      dimFilters: mergedFilters
    })
    if (seq !== querySeq) return
    lastSql.value = res.sql
    lastArgs.value = res.args
    const chartOpt = res.chart as Record<string, any>
    lastExploreChartXKeys = Array.isArray(chartOpt?.xAxis?.keys) ? chartOpt.xAxis.keys : []
    await nextTick()
    if (chartEl.value) {
      if (!chartInstance) {
        chartInstance = echarts.init(chartEl.value)
        chartInstance.on('dblclick', (params: any) => {
          const pt = extractExplorePoint(params)
          if (!pt) return
          const { recommended } = resolveDrillTargets(
            pt.dimCol,
            chartDrillStack.value.map((s) => s.dimCol),
            modelDimensions.value
          )
          if (recommended) {
            drillExploreInto(pt.dimCol, pt.rawKey, pt.label, recommended.colName)
          }
        })
        chartInstance.on('contextmenu', (params: any) => {
          const ev = params.event?.event as MouseEvent | undefined
          if (ev) ev.preventDefault()
          const pt = extractExplorePoint(params)
          if (!pt) return
          const { options } = resolveDrillTargets(
            pt.dimCol,
            chartDrillStack.value.map((s) => s.dimCol),
            modelDimensions.value
          )
          exploreCtxMenu.dimCol = pt.dimCol
          exploreCtxMenu.dimLabel = fieldLabel(pt.dimCol)
          exploreCtxMenu.rawKey = pt.rawKey
          exploreCtxMenu.valueLabel = pt.label
          exploreCtxMenu.targets = options
          exploreCtxMenu.x = ev ? ev.clientX : 200
          exploreCtxMenu.y = ev ? ev.clientY : 200
          exploreCtxMenu.visible = true
        })
      }
      lastExploreRawChartOpt = chartOpt
      chartInstance.setOption(decorateEChartsOption(chartOpt), true)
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
  return viewMode.value === 'table' ? runTable() : runChart()
}

function openDetailModal(cell: DataCell) {
  detailReq.value = {
    title: '单元格底层明细穿透',
    modelId: currentModelId.value,
    pms: cell.pms || {},
    startMonth: state.startMonth,
    endMonth: state.endMonth,
    dimFilters: state.dimFilters
  }
  detailVisible.value = true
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
        activeTab: viewMode.value === 'table' ? 'table' : 'chart',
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

    suppressAutoWatch = true
    const q = r.query as Record<string, any>
    if (q.tableState) Object.assign(state, q.tableState)
    if (q.chartState) Object.assign(chartState, q.chartState)
    viewMode.value = q.activeTab === 'chart' ? (chartState.chartType || 'line') : 'table'
    await nextTick()
    suppressAutoWatch = false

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

watch(
  () => [themeStyle.value, colorMode.value],
  () => {
    if (chartInstance && lastExploreRawChartOpt) {
      chartInstance.setOption(decorateEChartsOption(lastExploreRawChartOpt), true)
    }
  }
)

function handleResize() {
  chartInstance?.resize()
}

onMounted(() => {
  window.addEventListener('resize', handleResize)
  initModels()
})

onUnmounted(() => {
  if (debounceTimer) clearTimeout(debounceTimer)
  window.removeEventListener('resize', handleResize)
  chartInstance?.dispose()
})
</script>

<style scoped>
.explore-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.top-bar {
  padding: 10px 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.bar-label {
  font-size: 13px;
  font-weight: 500;
  color: var(--mini-muted);
}

.explore-workspace {
  display: grid;
  grid-template-columns: 248px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}

.field-panel {
  padding: 14px;
  position: sticky;
  top: 72px;
  max-height: calc(100vh - 96px);
  overflow-y: auto;
}

.field-group {
  margin-bottom: 16px;
}

.group-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--mini-muted);
  margin-bottom: 8px;
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

.dim-dot {
  background: #165dff;
}

.metric-dot {
  background: #009a29;
}

.field-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.field-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding: 6px 9px;
  border-radius: 6px;
  font-size: 13px;
  cursor: grab;
  border: 1px solid transparent;
  transition: background-color 0.14s, border-color 0.14s;
}

.dim-item {
  background: #f5f8ff;
  color: #1d2129;
}

.dim-item:hover,
.dim-item.is-active {
  background: #e8f3ff;
  border-color: #94bfff;
  color: #165dff;
}

.metric-item {
  background: #f4fbf5;
  color: #1d2129;
}

.metric-item:hover,
.metric-item.is-active {
  background: #e8ffea;
  border-color: #7be188;
  color: #009a29;
}

.field-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}

.field-acts {
  display: flex;
  gap: 3px;
  flex-shrink: 0;
}

.mini-act {
  border: 1px solid #bedaff;
  background: #ffffff;
  color: #165dff;
  font-size: 11px;
  padding: 1px 5px;
  border-radius: 4px;
  cursor: pointer;
}

.mini-act:hover {
  background: #165dff;
  color: #ffffff;
}

.agg-tag {
  font-size: 10px;
  color: #009a29;
  background: #ffffff;
  border: 1px solid #aff0b5;
  padding: 1px 5px;
  border-radius: 4px;
}

.canvas-col {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
}

.shelves-card {
  padding: 10px 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.shelf-row {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 34px;
  padding: 4px 8px;
  border-radius: 6px;
  background: #f8fafd;
  border: 1px dashed #dce3ef;
  transition: border-color 0.15s, background-color 0.15s;
}

.shelf-row.drop-over {
  border-color: #165dff;
  background: #e8f3ff;
}

.shelf-label {
  width: 46px;
  font-size: 12px;
  font-weight: 600;
  color: var(--mini-muted);
  flex-shrink: 0;
}

.shelf-pills {
  flex: 1;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.shelf-placeholder {
  font-size: 12px;
  color: #a9aeb8;
}

.shelf-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 8px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 500;
}

.dim-pill {
  background: #165dff;
  color: #ffffff;
}

.metric-pill {
  background: #009a29;
  color: #ffffff;
}

.pill-btn {
  border: none;
  background: rgba(255, 255, 255, 0.22);
  color: #ffffff;
  border-radius: 50%;
  width: 17px;
  height: 17px;
  font-size: 11px;
  line-height: 1;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.pill-btn:hover {
  background: rgba(255, 255, 255, 0.4);
}

.shelf-extras {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.compute-pop-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 6px;
}

.canvas-card {
  padding: 14px 18px 18px;
  min-height: 540px;
}

.canvas-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
}

.quick-calc-bar {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 8px;
  border-radius: 6px;
  background: #f7f9fc;
  border: 1px solid #e5e6eb;
}

.quick-calc-lbl {
  font-size: 11px;
  font-weight: 600;
  color: #4e5969;
  margin-right: 2px;
}

.quick-calc-pill {
  border: 1px solid #d9e2f3;
  background: #ffffff;
  color: #4e5969;
  border-radius: 999px;
  padding: 2px 9px;
  font-size: 12px;
  cursor: pointer;
  transition: all 0.14s;
}

.quick-calc-pill:hover {
  border-color: #165dff;
  color: #165dff;
}

.quick-calc-pill.is-on {
  background: #165dff;
  border-color: #165dff;
  color: #ffffff;
  font-weight: 500;
}

.cache-text {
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

.drill-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 10px;
  margin-bottom: 10px;
  border-radius: 6px;
  background: #f2f7ff;
  border: 1px solid #bedaff;
  font-size: 12px;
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

.chart-box {
  width: 100%;
  height: 460px;
}

.chart-drill-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--mini-muted);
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
