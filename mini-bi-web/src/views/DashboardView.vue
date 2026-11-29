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
        <a-button v-if="editMode" size="small" type="outline" @click="openAddCardDrawer">
          + 添加报表卡片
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

    <!-- 12 列自由编排栅格画布 -->
    <div v-if="layout.cards.length > 0" class="dash-grid" :class="{ 'is-editing': editMode }">
      <div
        v-for="(card, idx) in layout.cards"
        :key="card.cardId"
        class="mini-card dash-card"
        :style="{ gridColumn: `span ${card.span || 6}` }"
      >
        <div class="dash-card-hdr">
          <div class="card-title-wrap">
            <a-input v-if="editMode" v-model="card.title" size="mini" style="width: 190px" />
            <span v-else class="card-title">{{ card.title }}</span>
            <a-tag size="small" color="arcoblue">{{ card.viewType === 'chart' ? '图表' : '交叉表' }}</a-tag>
          </div>

          <a-space v-if="editMode" size="mini">
            <a-radio-group v-model="card.span" type="button" size="mini">
              <a-radio :value="4">1/3</a-radio>
              <a-radio :value="6">1/2</a-radio>
              <a-radio :value="8">2/3</a-radio>
              <a-radio :value="12">全宽</a-radio>
            </a-radio-group>
            <a-button v-if="idx > 0" size="mini" @click="moveCard(idx, -1)">←</a-button>
            <a-button v-if="idx < layout.cards.length - 1" size="mini" @click="moveCard(idx, 1)">→</a-button>
            <a-button size="mini" status="danger" type="text" @click="layout.cards.splice(idx, 1)">移除</a-button>
          </a-space>

          <a-link v-else style="font-size: 12px" @click="jumpToExplore(card)">去探索 →</a-link>
        </div>

        <ReportCardRenderer
          :card="card"
          :start-month="layout.startMonth"
          :end-month="layout.endMonth"
          :refresh-tick="refreshTick"
        />
      </div>
    </div>

    <div v-else class="mini-card empty-dash">
      <a-empty description="当前看板暂无卡片，点击「+ 添加报表卡片」从你的分析库中连续挑选加入" />
    </div>

    <!-- 右侧抽屉：连续勾选添加已保存报表卡片（无需反复开关弹窗） -->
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
import ReportCardRenderer from '@/components/ReportCardRenderer.vue'
import ShareAssetModal from '@/components/ShareAssetModal.vue'
import { getSavedUser } from '@/api/http'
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

const addCardDrawerVisible = ref(false)
const savedReports = ref<SavedReportSummary[]>([])
const reportKeyword = ref('')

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
  editMode.value = true
}

function triggerRefresh() {
  refreshTick.value++
}

function moveCard(idx: number, delta: number) {
  const target = idx + delta
  if (target < 0 || target >= layout.cards.length) return
  const tmp = layout.cards[idx]
  layout.cards[idx] = layout.cards[target]
  layout.cards[target] = tmp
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
      modelId: r.dset_id,
      reportId: r.report_id,
      query: cardQuery
    })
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
    const res = await saveDashboard({
      dash_id: currentDashId.value || undefined,
      dash_name: dashName.value.trim(),
      layout: {
        startMonth: layout.startMonth,
        endMonth: layout.endMonth,
        cards: layout.cards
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
  gap: 14px;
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

.dash-grid {
  display: grid;
  grid-template-columns: repeat(12, minmax(0, 1fr));
  gap: 16px;
}

.dash-grid.is-editing {
  padding: 12px;
  border-radius: 10px;
  border: 1.5px dashed #94bfff;
  background: rgba(232, 243, 255, 0.25);
}

.dash-card {
  padding: 14px 18px 16px;
  display: flex;
  flex-direction: column;
  transition: box-shadow 0.16s, border-color 0.16s;
}

.dash-card:hover {
  border-color: #bedaff;
  box-shadow: var(--mini-shadow-md);
}

.dash-card-hdr {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
  gap: 8px;
  flex-wrap: wrap;
}

.card-title-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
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
