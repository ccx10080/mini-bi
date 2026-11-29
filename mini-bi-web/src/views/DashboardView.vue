<template>
  <div class="dashboard-page">
    <!-- 顶部看板工具栏：看板切换 + 全局时间筛选联动 + 分享 + 编辑布局 + 保存 -->
    <div class="mini-card dash-toolbar">
      <a-space wrap size="medium">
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
          共享只读 · 创建人：{{ currentOwnerName || '管理员' }}
        </a-tag>

        <a-input
          v-if="editMode"
          v-model="dashName"
          size="small"
          placeholder="看板名称"
          style="width: 180px"
        />

        <span class="filter-label">全局时间：</span>
        <a-input
          v-model="layout.startMonth"
          size="small"
          style="width: 96px"
          placeholder="起如 202501"
          allow-clear
          @press-enter="triggerRefresh"
          @blur="triggerRefresh"
          @clear="triggerRefresh"
        />
        <span>~</span>
        <a-input
          v-model="layout.endMonth"
          size="small"
          style="width: 96px"
          placeholder="止如 202506"
          allow-clear
          @press-enter="triggerRefresh"
          @blur="triggerRefresh"
          @clear="triggerRefresh"
        />
        <a-button size="small" @click="triggerRefresh">刷新看板</a-button>
      </a-space>

      <a-space v-if="!isViewer" wrap>
        <a-button size="small" @click="openNewDashboard">+ 新建看板</a-button>
        <a-button
          v-if="currentDashId && canEditCurrent"
          size="small"
          @click="shareVisible = true"
        >
          分享
        </a-button>
        <a-button v-if="editMode" size="small" type="outline" @click="openAddCardModal">
          + 添加已保存报表
        </a-button>
        <a-button
          v-if="canEditCurrent || !currentDashId"
          size="small"
          :type="editMode ? 'outline' : 'secondary'"
          @click="editMode = !editMode"
        >
          {{ editMode ? '完成预览' : '编辑布局' }}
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
    <div v-if="layout.cards.length > 0" class="dash-grid">
      <div
        v-for="(card, idx) in layout.cards"
        :key="card.cardId"
        class="mini-card dash-card"
        :style="{ gridColumn: `span ${card.span || 6}` }"
      >
        <div class="dash-card-hdr">
          <div class="card-title-wrap">
            <a-input v-if="editMode" v-model="card.title" size="mini" style="width: 200px" />
            <span v-else class="card-title">{{ card.title }}</span>
            <a-tag size="small" color="arcoblue">{{ card.viewType === 'chart' ? '图表' : '交叉表' }}</a-tag>
          </div>

          <a-space v-if="editMode" size="mini">
            <a-select v-model="card.span" size="mini" style="width: 92px">
              <a-option :value="4">1/3 宽</a-option>
              <a-option :value="6">半宽</a-option>
              <a-option :value="8">2/3 宽</a-option>
              <a-option :value="12">全宽</a-option>
            </a-select>
            <a-button v-if="idx > 0" size="mini" @click="moveCard(idx, -1)">←</a-button>
            <a-button v-if="idx < layout.cards.length - 1" size="mini" @click="moveCard(idx, 1)">→</a-button>
            <a-button size="mini" status="danger" type="text" @click="layout.cards.splice(idx, 1)">移除</a-button>
          </a-space>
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
      <a-empty description="当前看板暂无卡片，点击「编辑布局」后添加你在多维探索中保存的分析报表" />
    </div>

    <!-- 弹窗：从 H2 已保存的报表库中添加卡片 -->
    <a-modal v-model:visible="addCardModalVisible" title="添加已保存的分析报表到看板" width="700px" :footer="false">
      <div v-if="savedReports.length === 0" style="padding: 16px 0">
        <a-empty description="还没有已保存的分析报表，请先去「多维探索」页点击「保存报表」" />
      </div>
      <a-table v-else :columns="reportCols" :data="savedReports" :pagination="false" size="small">
        <template #actions="{ record }">
          <a-button type="primary" size="mini" @click="addSavedReportCard(record.report_id)">
            加入看板
          </a-button>
        </template>
      </a-table>
    </a-modal>

    <!-- 分享弹窗 -->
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
import { useRoute } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import ReportCardRenderer from '@/components/ReportCardRenderer.vue'
import ShareAssetModal from '@/components/ShareAssetModal.vue'
import { getSavedUser } from '@/api/http'
import {
  deleteDashboard,
  getDashboard,
  listDashboards,
  saveDashboard,
  type DashboardLayout,
  type DashboardSummary
} from '@/api/dashboard'
import { getReport, listReports, type SavedReportSummary } from '@/api/olap'

const route = useRoute()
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

const addCardModalVisible = ref(false)
const savedReports = ref<SavedReportSummary[]>([])

const layout = reactive<DashboardLayout>({
  startMonth: '202501',
  endMonth: '202506',
  cards: []
})

const reportCols = [
  { title: '报表名称', dataIndex: 'report_name' },
  { title: '所属模型', dataIndex: 'dset_id', width: 150 },
  { title: '更新时间', dataIndex: 'updated_at', width: 175 },
  { title: '操作', slotName: 'actions', width: 100, align: 'center' as const }
]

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

async function openAddCardModal() {
  try {
    const res = await listReports()
    savedReports.value = res.reports
    addCardModalVisible.value = true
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
    addCardModalVisible.value = false
    Message.success(`已添加卡片：${r.report_name}`)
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
    Message.success('看板已持久化到 H2')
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
  gap: 16px;
}

.dash-toolbar {
  padding: 12px 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.filter-label {
  font-size: 13px;
  color: var(--mini-muted);
}

.dash-grid {
  display: grid;
  grid-template-columns: repeat(12, minmax(0, 1fr));
  gap: 16px;
}

.dash-card {
  padding: 14px 18px 16px;
  display: flex;
  flex-direction: column;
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
</style>
