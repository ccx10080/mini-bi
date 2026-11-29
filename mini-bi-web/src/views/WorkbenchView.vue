<template>
  <div class="workbench-page">
    <!-- 顶部欢迎栏与快捷操作 -->
    <div class="mini-card hero-bar">
      <div>
        <div class="hero-title">你好，{{ currentUser?.displayName || '分析师' }}</div>
        <div class="hero-sub">
          这里是你的个人工作台，集中管理自己保存的多维探索与数据看板，并查看团队分享给你的分析内容。
        </div>
      </div>
      <a-space wrap>
        <a-button @click="router.push('/explore')">+ 新建多维探索</a-button>
        <a-button v-if="!isViewer" type="primary" @click="router.push({ path: '/dashboard', query: { action: 'new' } })">
          + 新建数据看板
        </a-button>
      </a-space>
    </div>

    <!-- 4 项统计概览卡 -->
    <div class="kpi-row">
      <div class="mini-card kpi-card" @click="activeTab = 'my-reports'">
        <div class="kpi-label">我的多维探索</div>
        <div class="kpi-num">{{ stats.myReportCount }}</div>
      </div>
      <div class="mini-card kpi-card" @click="activeTab = 'my-dashboards'">
        <div class="kpi-label">我的数据看板</div>
        <div class="kpi-num">{{ stats.myDashboardCount }}</div>
      </div>
      <div class="mini-card kpi-card" @click="activeTab = 'shared'">
        <div class="kpi-label">分享给我的探索</div>
        <div class="kpi-num accent">{{ stats.sharedReportCount }}</div>
      </div>
      <div class="mini-card kpi-card" @click="activeTab = 'shared'">
        <div class="kpi-label">分享给我的看板</div>
        <div class="kpi-num accent">{{ stats.sharedDashboardCount }}</div>
      </div>
    </div>

    <!-- 资产列表主体 -->
    <div class="mini-card content-card">
      <div class="tabs-header">
        <a-tabs v-model:active-key="activeTab" style="flex: 1">
          <a-tab-pane key="my-reports" :title="`我的多维探索 (${myReports.length})`" />
          <a-tab-pane key="my-dashboards" :title="`我的数据看板 (${myDashboards.length})`" />
          <a-tab-pane key="shared" :title="`分享给我的 (${sharedReports.length + sharedDashboards.length})`" />
        </a-tabs>
        <a-input-search
          v-model="keyword"
          placeholder="搜索报表或看板名称..."
          size="small"
          style="width: 240px"
          allow-clear
        />
      </div>

      <!-- Tab 1: 我的多维探索 -->
      <div v-if="activeTab === 'my-reports'">
        <a-table
          v-if="filteredMyReports.length > 0"
          :columns="reportCols"
          :data="filteredMyReports"
          :loading="loading"
          :pagination="false"
          :bordered="{ cell: true }"
        >
          <template #name="{ record }">
            <a-link style="font-weight: 500" @click="openReport(record.report_id)">
              {{ record.report_name }}
            </a-link>
          </template>
          <template #scope="{ record }">
            <a-tag :color="scopeColor(record.share_scope)" size="small">
              {{ scopeLabel(record.share_scope) }}
            </a-tag>
          </template>
          <template #actions="{ record }">
            <a-space>
              <a-link @click="openReport(record.report_id)">打开探索</a-link>
              <a-link v-if="!isViewer" @click="openShare('REPORT', record.report_id, record.report_name)">分享</a-link>
              <a-popconfirm v-if="!isViewer" content="确认删除该多维探索报表？" @ok="handleDeleteReport(record.report_id)">
                <a-link status="danger">删除</a-link>
              </a-popconfirm>
            </a-space>
          </template>
        </a-table>
        <a-empty v-else description="你还没有保存过多维探索报表，点击右上角「+ 新建多维探索」开始分析" />
      </div>

      <!-- Tab 2: 我的数据看板 -->
      <div v-else-if="activeTab === 'my-dashboards'">
        <a-table
          v-if="filteredMyDashboards.length > 0"
          :columns="dashCols"
          :data="filteredMyDashboards"
          :loading="loading"
          :pagination="false"
          :bordered="{ cell: true }"
        >
          <template #name="{ record }">
            <a-link style="font-weight: 500" @click="openDashboard(record.dash_id)">
              {{ record.dash_name }}
            </a-link>
          </template>
          <template #scope="{ record }">
            <a-tag :color="scopeColor(record.share_scope)" size="small">
              {{ scopeLabel(record.share_scope) }}
            </a-tag>
          </template>
          <template #actions="{ record }">
            <a-space>
              <a-link @click="openDashboard(record.dash_id)">进入看板</a-link>
              <a-link v-if="!isViewer" @click="openShare('DASHBOARD', record.dash_id, record.dash_name)">分享</a-link>
              <a-popconfirm v-if="!isViewer" content="确认删除该数据看板？" @ok="handleDeleteDashboard(record.dash_id)">
                <a-link status="danger">删除</a-link>
              </a-popconfirm>
            </a-space>
          </template>
        </a-table>
        <a-empty v-else description="你还没有创建过数据看板，点击右上角「+ 新建数据看板」自由编排" />
      </div>

      <!-- Tab 3: 分享给我的（合并展示共享看板与共享探索） -->
      <div v-else class="shared-section">
        <div class="sub-heading">共享数据看板（{{ filteredSharedDashboards.length }}）</div>
        <a-table
          v-if="filteredSharedDashboards.length > 0"
          :columns="sharedDashCols"
          :data="filteredSharedDashboards"
          :loading="loading"
          :pagination="false"
          :bordered="{ cell: true }"
          style="margin-bottom: 20px"
        >
          <template #name="{ record }">
            <a-link style="font-weight: 500" @click="openDashboard(record.dash_id)">
              {{ record.dash_name }}
            </a-link>
          </template>
          <template #scope="{ record }">
            <a-tag :color="scopeColor(record.share_scope)" size="small">{{ scopeLabel(record.share_scope) }}</a-tag>
          </template>
          <template #actions="{ record }">
            <a-link @click="openDashboard(record.dash_id)">查看看板</a-link>
          </template>
        </a-table>
        <a-empty v-else description="暂无他人分享的数据看板" style="margin-bottom: 16px" />

        <div class="sub-heading">共享多维探索（{{ filteredSharedReports.length }}）</div>
        <a-table
          v-if="filteredSharedReports.length > 0"
          :columns="sharedReportCols"
          :data="filteredSharedReports"
          :loading="loading"
          :pagination="false"
          :bordered="{ cell: true }"
        >
          <template #name="{ record }">
            <a-link style="font-weight: 500" @click="openReport(record.report_id)">
              {{ record.report_name }}
            </a-link>
          </template>
          <template #scope="{ record }">
            <a-tag :color="scopeColor(record.share_scope)" size="small">{{ scopeLabel(record.share_scope) }}</a-tag>
          </template>
          <template #actions="{ record }">
            <a-link @click="openReport(record.report_id)">打开查看</a-link>
          </template>
        </a-table>
        <a-empty v-else description="暂无他人分享的多维探索" />
      </div>
    </div>

    <!-- 分享设置弹窗 -->
    <ShareAssetModal
      v-model:visible="shareModal.visible"
      :asset-type="shareModal.assetType"
      :asset-id="shareModal.assetId"
      :asset-name="shareModal.assetName"
      @saved="loadWorkbench"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import ShareAssetModal from '@/components/ShareAssetModal.vue'
import { getSavedUser } from '@/api/http'
import { deleteDashboard } from '@/api/dashboard'
import { deleteReport } from '@/api/olap'
import {
  fetchWorkbench,
  type AssetType,
  type ShareScope,
  type WorkbenchDashboardItem,
  type WorkbenchReportItem
} from '@/api/workbench'

const router = useRouter()
const currentUser = computed(() => getSavedUser())
const isViewer = computed(() => currentUser.value?.role === 'VIEWER')

const loading = ref(false)
const activeTab = ref<'my-reports' | 'my-dashboards' | 'shared'>('my-reports')
const keyword = ref('')

const stats = reactive({
  myReportCount: 0,
  myDashboardCount: 0,
  sharedReportCount: 0,
  sharedDashboardCount: 0
})

const myReports = ref<WorkbenchReportItem[]>([])
const myDashboards = ref<WorkbenchDashboardItem[]>([])
const sharedReports = ref<WorkbenchReportItem[]>([])
const sharedDashboards = ref<WorkbenchDashboardItem[]>([])

const shareModal = reactive<{
  visible: boolean
  assetType: AssetType
  assetId: string
  assetName: string
}>({
  visible: false,
  assetType: 'REPORT',
  assetId: '',
  assetName: ''
})

const reportCols = [
  { title: '报表名称', slotName: 'name', minWidth: 220 },
  { title: '所属模型', dataIndex: 'dset_id', width: 170 },
  { title: '分享状态', slotName: 'scope', width: 120, align: 'center' as const },
  { title: '更新时间', dataIndex: 'updated_at', width: 190 },
  { title: '操作', slotName: 'actions', width: 190, align: 'center' as const }
]

const dashCols = [
  { title: '看板名称', slotName: 'name', minWidth: 240 },
  { title: '分享状态', slotName: 'scope', width: 120, align: 'center' as const },
  { title: '更新时间', dataIndex: 'updated_at', width: 190 },
  { title: '操作', slotName: 'actions', width: 190, align: 'center' as const }
]

const sharedDashCols = [
  { title: '看板名称', slotName: 'name', minWidth: 240 },
  { title: '创建人', dataIndex: 'owner_name', width: 140 },
  { title: '共享方式', slotName: 'scope', width: 120, align: 'center' as const },
  { title: '更新时间', dataIndex: 'updated_at', width: 190 },
  { title: '操作', slotName: 'actions', width: 120, align: 'center' as const }
]

const sharedReportCols = [
  { title: '报表名称', slotName: 'name', minWidth: 220 },
  { title: '所属模型', dataIndex: 'dset_id', width: 160 },
  { title: '创建人', dataIndex: 'owner_name', width: 140 },
  { title: '共享方式', slotName: 'scope', width: 120, align: 'center' as const },
  { title: '操作', slotName: 'actions', width: 120, align: 'center' as const }
]

const filteredMyReports = computed(() => filterByKw(myReports.value, (r) => r.report_name))
const filteredMyDashboards = computed(() => filterByKw(myDashboards.value, (d) => d.dash_name))
const filteredSharedReports = computed(() => filterByKw(sharedReports.value, (r) => r.report_name))
const filteredSharedDashboards = computed(() => filterByKw(sharedDashboards.value, (d) => d.dash_name))

function filterByKw<T>(arr: T[], getter: (item: T) => string) {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return arr
  return arr.filter((x) => (getter(x) || '').toLowerCase().includes(kw))
}

function scopeLabel(scope: ShareScope) {
  if (scope === 'ALL') return '全员可见'
  if (scope === 'USERS') return '指定成员'
  return '仅自己'
}

function scopeColor(scope: ShareScope) {
  if (scope === 'ALL') return 'green'
  if (scope === 'USERS') return 'arcoblue'
  return 'gray'
}

async function loadWorkbench() {
  loading.value = true
  try {
    const res = await fetchWorkbench()
    Object.assign(stats, res.stats)
    myReports.value = res.myReports
    myDashboards.value = res.myDashboards
    sharedReports.value = res.sharedReports
    sharedDashboards.value = res.sharedDashboards
    // 若自己尚无保存内容但有共享内容，默认切到「分享给我的」更直观
    if (res.myReports.length === 0 && res.myDashboards.length === 0 && (res.sharedDashboards.length > 0 || res.sharedReports.length > 0)) {
      activeTab.value = 'shared'
    }
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

function openReport(reportId: string) {
  router.push({ path: '/explore', query: { reportId } })
}

function openDashboard(dashId: string) {
  router.push({ path: '/dashboard', query: { dashId } })
}

function openShare(assetType: AssetType, assetId: string, assetName: string) {
  shareModal.assetType = assetType
  shareModal.assetId = assetId
  shareModal.assetName = assetName
  shareModal.visible = true
}

async function handleDeleteReport(reportId: string) {
  try {
    await deleteReport(reportId)
    Message.success('探索报表已删除')
    await loadWorkbench()
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function handleDeleteDashboard(dashId: string) {
  try {
    await deleteDashboard(dashId)
    Message.success('数据看板已删除')
    await loadWorkbench()
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

onMounted(loadWorkbench)
</script>

<style scoped>
.workbench-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.hero-bar {
  padding: 18px 22px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.hero-title {
  font-size: 18px;
  font-weight: 600;
  color: #1d2129;
}

.hero-sub {
  font-size: 13px;
  color: var(--mini-muted);
  margin-top: 4px;
}

.kpi-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.kpi-card {
  padding: 16px 20px;
  cursor: pointer;
  transition: border-color 0.15s, transform 0.15s;
}

.kpi-card:hover {
  border-color: #94bfff;
  transform: translateY(-1px);
}

.kpi-label {
  font-size: 13px;
  color: var(--mini-muted);
}

.kpi-num {
  font-size: 28px;
  font-weight: 700;
  color: #1d2129;
  margin-top: 6px;
}

.kpi-num.accent {
  color: #165dff;
}

.content-card {
  padding: 14px 20px 22px;
}

.tabs-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.sub-heading {
  font-size: 14px;
  font-weight: 600;
  color: #1d2129;
  margin: 4px 0 10px;
}
</style>
