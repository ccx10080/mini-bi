<template>
  <div class="dashboard-page">
    <!-- 顶部看板工具栏：看板切换 + 快捷时间预设 + 编辑与分享 -->
    <div class="mini-card dash-toolbar">
      <a-space wrap size="small">
        <a-select
          v-model="currentDashId"
          size="small"
          style="width: 220px"
          placeholder="选择看板"
          @change="onSelectDashboard"
        >
          <a-option v-for="d in dashboards" :key="d.dash_id" :value="d.dash_id">
            {{ d.dash_name }}
          </a-option>
        </a-select>

        <a-tag v-if="currentDashId && !canEditCurrent" color="orangered" size="small">
          共享只读 · {{ currentOwnerName || '管理员' }}
        </a-tag>

        <a-input
          v-if="editMode"
          v-model="dashName"
          size="small"
          placeholder="看板名称"
          style="width: 180px"
        />

        <span class="divider-v" />

        <a-button
          v-for="p in timePresets"
          :key="p.label"
          size="mini"
          :type="layout.startMonth === p.start && layout.endMonth === p.end ? 'primary' : 'secondary'"
          @click="applyTimePreset(p.start, p.end)"
        >
          {{ p.label }}
        </a-button>

        <a-input
          v-model="layout.startMonth"
          size="mini"
          style="width: 82px"
          placeholder="起"
          allow-clear
          @press-enter="triggerRefresh"
          @blur="triggerRefresh"
          @clear="triggerRefresh"
        />
        <span style="color: #86909c">~</span>
        <a-input
          v-model="layout.endMonth"
          size="mini"
          style="width: 82px"
          placeholder="止"
          allow-clear
          @press-enter="triggerRefresh"
          @blur="triggerRefresh"
          @clear="triggerRefresh"
        />
        <a-button size="mini" @click="triggerRefresh">刷新</a-button>
      </a-space>

      <a-space v-if="!isViewer" wrap size="small">
        <a-button size="small" @click="openNewDashboard">+ 新建看板</a-button>
        <a-button v-if="currentDashId && canEditCurrent" size="small" @click="shareVisible = true">
          分享
        </a-button>
        <a-button v-if="editMode" size="small" type="outline" @click="openKpiModal">
          + KPI 指标卡
        </a-button>
        <a-button v-if="editMode" size="small" type="outline" @click="openAddCardDrawer">
          + 报表卡片
        </a-button>
        <a-button v-if="editMode && layout.cards.length > 0" size="small" @click="compactGrid">
          自动整理
        </a-button>
        <a-button
          v-if="canEditCurrent || !currentDashId"
          size="small"
          :type="editMode ? 'outline' : 'secondary'"
          @click="editMode = !editMode"
        >
          {{ editMode ? '预览模式' : '编辑布局' }}
        </a-button>
        <a-button v-if="editMode" type="primary" size="small" :loading="saving" @click="handleSaveDashboard">
          保存看板
        </a-button>
        <a-popconfirm
          v-if="editMode && currentDashId && canEditCurrent"
          content="确认删除当前看板？"
          @ok="handleDeleteDashboard"
        >
          <a-button size="small" status="danger">删除</a-button>
        </a-popconfirm>
      </a-space>
    </div>

    <!-- 交叉联动状态条（Power BI 式跨图表联动提示） -->
    <div v-if="crossFilter" class="cross-banner">
      <a-space>
        <span class="cross-dot" />
        <span>
          图表交叉联动中：<strong>{{ crossFilter.dimCol }} = {{ crossFilter.label }}</strong>（其余卡片已自动同步过滤）
        </span>
      </a-space>
      <a-button size="mini" type="primary" @click="crossFilter = null">清除联动</a-button>
    </div>
    <div v-else-if="editMode && layout.cards.length > 0" class="cross-hint edit-hint">
      编辑画布：按住卡片标题栏可自由拖拽换位，拖动卡片右侧、底部或右下角手柄可自由缩放尺寸，完成后点击「保存看板」。
    </div>
    <div v-else-if="!editMode && layout.cards.length > 0" class="cross-hint">
      提示：单击图表数据点触发跨卡片联动筛选，双击数据点按层级下钻，右键可选择下钻维度或查看底层明细抽屉。
    </div>

    <!-- 12 列自由拖拽与边角缩放栅格画布 -->
    <DashboardGridCanvas
      v-if="layout.cards.length > 0"
      ref="gridRef"
      :cards="layout.cards"
      :edit-mode="editMode"
      :cross-filter-source-id="crossFilter?.sourceCardId || null"
      @remove="removeCard"
      @explore="jumpToExplore"
    >
      <template #default="{ card }">
        <ReportCardRenderer
          :card="card"
          :start-month="layout.startMonth"
          :end-month="layout.endMonth"
          :refresh-tick="refreshTick"
          :cross-filter="crossFilter"
          @cross-filter="onCardCrossFilter"
          @drill-detail="openDetailDrawer"
        />
      </template>
    </DashboardGridCanvas>

    <div v-else class="mini-card empty-dash">
      <a-empty description="当前看板暂无卡片，点击「+ KPI 指标卡」或「+ 报表卡片」开始编排" />
    </div>

    <!-- 右侧抽屉：连续勾选添加已保存报表卡片 -->
    <a-drawer v-model:visible="addCardDrawerVisible" title="添加已保存的分析报表" :width="440" :footer="false">
      <a-input-search v-model="reportKeyword" placeholder="搜索报表名称..." size="small" allow-clear style="margin-bottom: 12px" />
      <div v-if="filteredReports.length === 0" style="padding: 20px 0">
        <a-empty description="暂无匹配的已保存报表，可先去「多维探索」保存" />
      </div>
      <div v-else class="drawer-report-list">
        <div v-for="r in filteredReports" :key="r.report_id" class="drawer-report-item">
          <div>
            <div class="dr-name">{{ r.report_name }}</div>
            <div class="dr-meta">模型：{{ r.dset_id }} · {{ r.owner_name || '管理员' }}</div>
          </div>
          <a-button type="primary" size="mini" @click="addSavedReportCard(r.report_id)">+ 加入</a-button>
        </div>
      </div>
    </a-drawer>

    <!-- 弹窗：一键添加 KPI 大数字指标卡 -->
    <a-modal v-model:visible="kpiModalVisible" title="添加 KPI 大数字指标卡" ok-text="加入看板" @ok="confirmAddKpiCard">
      <a-form :model="kpiForm" layout="vertical">
        <a-form-item label="卡片标题" required>
          <a-input v-model="kpiForm.title" placeholder="例如：累计销售额" />
        </a-form-item>
        <a-form-item label="所属语义模型" required>
          <a-select v-model="kpiForm.modelId" @change="onKpiModelChange">
            <a-option v-for="m in modelList" :key="m.dset_id" :value="m.dset_id">
              {{ m.dset_name }}
            </a-option>
          </a-select>
        </a-form-item>
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item label="核心指标" required>
              <a-select v-model="kpiForm.kpi">
                <a-option v-for="f in kpiModelMetrics" :key="f.colName" :value="f.colName">
                  {{ f.label }} ({{ f.colName }})
                </a-option>
              </a-select>
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="趋势时间维度">
              <a-select v-model="kpiForm.trendDim">
                <a-option v-for="f in kpiModelDims" :key="f.colName" :value="f.colName">
                  {{ f.label }} ({{ f.colName }})
                </a-option>
              </a-select>
            </a-form-item>
          </a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item label="展示单位（可选）">
              <a-input v-model="kpiForm.unit" placeholder="例如：万元 / 件" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="卡片宽度">
              <a-select v-model="kpiForm.span">
                <a-option :value="4">1/3 宽（一行 3 张）</a-option>
                <a-option :value="6">半宽（一行 2 张）</a-option>
                <a-option :value="12">全宽</a-option>
              </a-select>
            </a-form-item>
          </a-col>
        </a-row>
      </a-form>
    </a-modal>

    <!-- 右侧抽屉：底层明细钻取（Drillthrough） -->
    <DetailDrillDrawer v-model:visible="detailDrawerVisible" :request="detailDrawerReq" />

    <ShareAssetModal
      v-model:visible="shareVisible"
      asset-type="DASHBOARD"
      :asset-id="currentDashId"
      :asset-name="dashName"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import DashboardGridCanvas from '@/components/DashboardGridCanvas.vue'
import DetailDrillDrawer, { type DrillDetailRequest } from '@/components/DetailDrillDrawer.vue'
import { ensureCardCoordinates } from '@/utils/gridLayout'
import ReportCardRenderer, { type CrossFilterPayload } from '@/components/ReportCardRenderer.vue'
import ShareAssetModal from '@/components/ShareAssetModal.vue'
import { getSavedUser } from '@/api/http'
import { getModel, listModels, type SemanticField } from '@/api/model'
import {
  deleteDashboard,
  getDashboard,
  listDashboards,
  saveDashboard,
  type DashboardCardConfig,
  type DashboardLayout,
  type DashboardSummary
} from '@/api/dashboard'
import { getReport, listReports, type SavedReportSummary } from '@/api/olap'

const route = useRoute()
const router = useRouter()
const isViewer = computed(() => getSavedUser()?.role === 'VIEWER')

const dashboards = ref<DashboardSummary[]>([])
const currentDashId = ref('')
const dashName = ref('新建数据看板')
const canEditCurrent = ref(false)
const currentOwnerName = ref('')
const editMode = ref(false)
const saving = ref(false)
const refreshTick = ref(0)
const shareVisible = ref(false)
const crossFilter = ref<CrossFilterPayload | null>(null)
const gridRef = ref<InstanceType<typeof DashboardGridCanvas> | null>(null)
const detailDrawerVisible = ref(false)
const detailDrawerReq = ref<DrillDetailRequest | null>(null)

const addCardDrawerVisible = ref(false)
const savedReports = ref<SavedReportSummary[]>([])
const reportKeyword = ref('')

// 添加 KPI 指标卡弹窗
const kpiModalVisible = ref(false)
const modelList = ref<Array<Record<string, string>>>([])
const kpiModelMetrics = ref<SemanticField[]>([])
const kpiModelDims = ref<SemanticField[]>([])
const kpiForm = reactive({
  title: '累计销售额',
  modelId: 'dset_sales_demo',
  kpi: 'amount',
  trendDim: 'ym',
  unit: '万元',
  span: 4
})

const timePresets = [
  { label: '2025 Q1', start: '202501', end: '202503' },
  { label: '2025 上半年', start: '202501', end: '202506' },
  { label: '2024 全年', start: '202401', end: '202412' },
  { label: '全部', start: '', end: '' }
]

const layout = reactive<DashboardLayout>({
  startMonth: '202501',
  endMonth: '202506',
  cards: []
})

const filteredReports = computed(() => {
  const kw = reportKeyword.value.trim().toLowerCase()
  if (!kw) return savedReports.value
  return savedReports.value.filter((r) => r.report_name.toLowerCase().includes(kw))
})

function openDetailDrawer(req: DrillDetailRequest) {
  detailDrawerReq.value = req
  detailDrawerVisible.value = true
}

function compactGrid() {
  gridRef.value?.compact()
  Message.success('已自动整理卡片布局')
}

function removeCard(idx: number) {
  layout.cards.splice(idx, 1)
}

function onCardCrossFilter(payload: CrossFilterPayload) {
  if (
    crossFilter.value &&
    crossFilter.value.sourceCardId === payload.sourceCardId &&
    crossFilter.value.dimCol === payload.dimCol &&
    crossFilter.value.value === payload.value
  ) {
    crossFilter.value = null
  } else {
    crossFilter.value = payload
  }
}

function applyTimePreset(start: string, end: string) {
  layout.startMonth = start
  layout.endMonth = end
  triggerRefresh()
}

function jumpToExplore(card: DashboardCardConfig) {
  if (card.reportId) {
    router.push({ path: '/explore', query: { reportId: card.reportId } })
  } else {
    router.push({ path: '/explore', query: { modelId: card.modelId } })
  }
}

async function openKpiModal() {
  try {
    const res = await listModels()
    modelList.value = res.models
    kpiForm.modelId = modelList.value[0]?.dset_id || 'dset_sales_demo'
    await onKpiModelChange(kpiForm.modelId)
    kpiModalVisible.value = true
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function onKpiModelChange(val: unknown) {
  const id = String(val)
  const m = await getModel(id)
  const fields = m.model.fields || []
  kpiModelMetrics.value = fields.filter((f) => f.semanticType === 'metric' && f.enabled !== false)
  kpiModelDims.value = fields.filter((f) => f.semanticType === 'dimension' && f.enabled !== false)
  kpiForm.kpi = kpiModelMetrics.value[0]?.colName || ''
  kpiForm.title = kpiModelMetrics.value[0]?.label ? `累计${kpiModelMetrics.value[0].label}` : '核心指标'
  kpiForm.unit = kpiModelMetrics.value[0]?.unit || ''
  const timeDim = kpiModelDims.value.find((d) => ['month', 'day', 'quarter', 'year'].includes(d.dimType))
  kpiForm.trendDim = timeDim?.colName || kpiModelDims.value[0]?.colName || ''
}

function confirmAddKpiCard() {
  if (!kpiForm.title.trim() || !kpiForm.kpi) {
    Message.warning('请填写标题并选择核心指标')
    return false
  }
  layout.cards.push({
    cardId: 'card_kpi_' + Date.now(),
    title: kpiForm.title.trim(),
    viewType: 'kpi',
    span: kpiForm.span,
    w: kpiForm.span,
    h: 4,
    modelId: kpiForm.modelId,
    query: {
      kpi: kpiForm.kpi,
      trendDim: kpiForm.trendDim,
      unit: kpiForm.unit
    }
  })
  ensureCardCoordinates(layout.cards)
  kpiModalVisible.value = false
  Message.success(`已添加 KPI 指标卡：${kpiForm.title}`)
}

async function loadDashboards() {
  try {
    const res = await listDashboards()
    dashboards.value = res.dashboards

    if (route.query.action === 'new' && !isViewer.value) {
      openNewDashboard()
      return
    }
    const qDashId = route.query.dashId as string | undefined
    const targetId = qDashId && dashboards.value.some((d) => d.dash_id === qDashId)
      ? qDashId
      : (currentDashId.value || dashboards.value[0]?.dash_id || '')

    if (targetId) {
      currentDashId.value = targetId
      await loadDashboardDetail(targetId)
    }
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function onSelectDashboard(val: unknown) {
  editMode.value = false
  crossFilter.value = null
  await loadDashboardDetail(String(val))
}

async function loadDashboardDetail(dashId: string) {
  try {
    const res = await getDashboard(dashId)
    dashName.value = res.dashboard.dash_name
    canEditCurrent.value = Boolean(res.dashboard.can_edit) && !isViewer.value
    currentOwnerName.value = res.dashboard.owner_name || ''
    layout.startMonth = res.dashboard.layout.startMonth || ''
    layout.endMonth = res.dashboard.layout.endMonth || ''
    layout.cards = Array.isArray(res.dashboard.layout.cards) ? [...res.dashboard.layout.cards] : []
    ensureCardCoordinates(layout.cards)
    crossFilter.value = null
    refreshTick.value++
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

function openNewDashboard() {
  currentDashId.value = ''
  dashName.value = '新建数据看板'
  canEditCurrent.value = !isViewer.value
  currentOwnerName.value = ''
  layout.startMonth = '202501'
  layout.endMonth = '202506'
  layout.cards = []
  crossFilter.value = null
  editMode.value = true
}

function triggerRefresh() {
  refreshTick.value++
}

async function openAddCardDrawer() {
  try {
    const res = await listReports()
    savedReports.value = res.reports
    addCardDrawerVisible.value = true
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function addSavedReportCard(reportId: string) {
  try {
    const res = await getReport(reportId)
    const r = res.report
    const q = (r.query || {}) as Record<string, any>
    const viewType = q.activeTab === 'chart' ? 'chart' : 'table'
    const cardQuery = viewType === 'chart'
      ? { ...(q.chartState || {}), dimFilters: q.tableState?.dimFilters || {} }
      : (q.tableState || {})

    layout.cards.push({
      cardId: 'card_' + Date.now() + '_' + Math.floor(Math.random() * 1000),
      title: r.report_name,
      viewType,
      span: 6,
      w: 6,
      h: 8,
      modelId: r.dset_id,
      reportId: r.report_id,
      query: cardQuery
    })
    ensureCardCoordinates(layout.cards)
    Message.success(`已加入画布：${r.report_name}`)
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function handleSaveDashboard() {
  if (!dashName.value.trim()) {
    Message.warning('请输入看板名称')
    return
  }
  saving.value = true
  try {
    ensureCardCoordinates(layout.cards)
    const res = await saveDashboard({
      dash_id: currentDashId.value || undefined,
      dash_name: dashName.value.trim(),
      layout: {
        startMonth: layout.startMonth,
        endMonth: layout.endMonth,
        cards: layout.cards.map((c) => ({
          ...c,
          span: c.w ?? c.span ?? 6
        }))
      }
    })
    currentDashId.value = res.dashboard.dash_id
    canEditCurrent.value = Boolean(res.dashboard.can_edit) && !isViewer.value
    editMode.value = false
    Message.success('看板已保存')
    const listRes = await listDashboards()
    dashboards.value = listRes.dashboards
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

async function handleDeleteDashboard() {
  if (!currentDashId.value) return
  try {
    await deleteDashboard(currentDashId.value)
    Message.success('看板已删除')
    currentDashId.value = ''
    layout.cards = []
    await loadDashboards()
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

onMounted(loadDashboards)
</script>

<style scoped>
.dashboard-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.dash-toolbar {
  padding: 12px 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.divider-v {
  width: 1px;
  height: 16px;
  background: #e5e6eb;
  margin: 0 4px;
}

.cross-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 16px;
  border-radius: 8px;
  background: #e8f3ff;
  border: 1px solid #94bfff;
  color: #165dff;
  font-size: 13px;
}

.cross-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #165dff;
  display: inline-block;
}

.cross-hint {
  font-size: 12px;
  color: var(--mini-muted);
  padding: 0 4px;
}

.edit-hint {
  color: #165dff;
}

.empty-dash {
  padding: 48px 20px;
}

.drawer-report-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.drawer-report-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 14px;
  border: 1px solid var(--mini-border);
  border-radius: 8px;
  background: #fafbfd;
}

.dr-name {
  font-size: 14px;
  font-weight: 600;
  color: #1d2129;
}

.dr-meta {
  font-size: 12px;
  color: var(--mini-muted);
  margin-top: 3px;
}
</style>
