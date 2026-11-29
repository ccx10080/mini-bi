<template>
  <div class="workbench-page">
    <!-- 顶部欢迎与快捷行动条 -->
    <div class="mini-card hero-bar">
      <div>
        <div class="hero-title">你好，{{ currentUser?.displayName || '分析师' }}</div>
        <div class="hero-sub">
          一站式管理你的多维探索与数据看板，支持按成员或全员一键分享协作。
        </div>
      </div>
      <a-space wrap>
        <a-button @click="router.push('/explore')">+ 新建多维探索</a-button>
        <a-button v-if="!isViewer" type="primary" @click="router.push({ path: '/dashboard', query: { action: 'new' } })">
          + 新建数据看板
        </a-button>
      </a-space>
    </div>

    <!-- 4 项可点击统计卡（点击直接切换对应分类） -->
    <div class="kpi-row">
      <div
        class="mini-card kpi-card"
        :class="{ 'kpi-active': activeTab === 'my-reports' }"
        @click="activeTab = 'my-reports'"
      >
        <div class="kpi-label">我的多维探索</div>
        <div class="kpi-num">{{ stats.myReportCount }}</div>
      </div>
      <div
        class="mini-card kpi-card"
        :class="{ 'kpi-active': activeTab === 'my-dashboards' }"
        @click="activeTab = 'my-dashboards'"
      >
        <div class="kpi-label">我的数据看板</div>
        <div class="kpi-num">{{ stats.myDashboardCount }}</div>
      </div>
      <div
        class="mini-card kpi-card"
        :class="{ 'kpi-active': activeTab === 'shared' }"
        @click="activeTab = 'shared'"
      >
        <div class="kpi-label">分享给我的探索</div>
        <div class="kpi-num accent">{{ stats.sharedReportCount }}</div>
      </div>
      <div
        class="mini-card kpi-card"
        :class="{ 'kpi-active': activeTab === 'shared' }"
        @click="activeTab = 'shared'"
      >
        <div class="kpi-label">分享给我的看板</div>
        <div class="kpi-num accent">{{ stats.sharedDashboardCount }}</div>
      </div>
    </div>

    <!-- 主内容卡片区：视觉卡片网格替代传统枯燥后台表格 -->
    <div class="mini-card content-card">
      <div class="tabs-header">
        <a-radio-group v-model="activeTab" type="button" size="medium">
          <a-radio value="my-reports">我的多维探索 ({{ myReports.length }})</a-radio>
          <a-radio value="my-dashboards">我的数据看板 ({{ myDashboards.length }})</a-radio>
          <a-radio value="shared">分享给我的 ({{ sharedReports.length + sharedDashboards.length }})</a-radio>
        </a-radio-group>

        <a-space wrap size="small">
          <a-radio-group v-if="activeTab !== 'shared'" v-model="scopeFilter" type="button" size="small">
            <a-radio value="ALL_ITEMS">全部</a-radio>
            <a-radio value="PRIVATE">仅自己</a-radio>
            <a-radio value="SHARED">已分享</a-radio>
          </a-radio-group>
          <a-input-search
            v-model="keyword"
            placeholder="快速搜索名称或模型..."
            size="small"
            style="width: 230px"
            allow-clear
          />
        </a-space>
      </div>

      <a-spin :loading="loading" style="width: 100%; display: block; min-height: 180px">
        <!-- Tab 1: 我的多维探索 -->
        <template v-if="activeTab === 'my-reports'">
          <div v-if="filteredMyReports.length > 0" class="asset-grid">
            <div
              v-for="r in filteredMyReports"
              :key="r.report_id"
              class="asset-card"
              @click="openReport(r.report_id)"
            >
              <div class="asset-top">
                <span class="asset-badge report-badge">多维探索</span>
                <a-tag :color="scopeColor(r.share_scope)" size="small">{{ scopeLabel(r.share_scope) }}</a-tag>
              </div>
              <div class="asset-title">{{ r.report_name }}</div>
              <div class="asset-meta">
                <span>模型：{{ r.dset_id }}</span>
                <span>{{ formatTime(r.updated_at) }}</span>
              </div>
              <div class="asset-actions" @click.stop>
                <a-button size="mini" type="primary" @click="openReport(r.report_id)">打开分析</a-button>
                <a-button v-if="!isViewer" size="mini" @click="openShare('REPORT', r.report_id, r.report_name)">分享</a-button>
                <a-popconfirm v-if="!isViewer" content="确认删除该多维探索？" @ok="handleDeleteReport(r.report_id)">
                  <a-button size="mini" status="danger" type="text">删除</a-button>
                </a-popconfirm>
              </div>
            </div>
          </div>
          <a-empty v-else description="暂无保存的多维探索，去「多维探索」分析并一键保存吧" />
        </template>

        <!-- Tab 2: 我的数据看板 -->
        <template v-else-if="activeTab === 'my-dashboards'">
          <div v-if="filteredMyDashboards.length > 0" class="asset-grid">
            <div
              v-for="d in filteredMyDashboards"
              :key="d.dash_id"
              class="asset-card"
              @click="openDashboard(d.dash_id)"
            >
              <div class="asset-top">
                <span class="asset-badge dash-badge">数据看板</span>
                <a-tag :color="scopeColor(d.share_scope)" size="small">{{ scopeLabel(d.share_scope) }}</a-tag>
              </div>
              <div class="asset-title">{{ d.dash_name }}</div>
              <div class="asset-meta">
                <span>看板 ID：{{ d.dash_id }}</span>
                <span>{{ formatTime(d.updated_at) }}</span>
              </div>
              <div class="asset-actions" @click.stop>
                <a-button size="mini" type="primary" @click="openDashboard(d.dash_id)">进入看板</a-button>
                <a-button v-if="!isViewer" size="mini" @click="openShare('DASHBOARD', d.dash_id, d.dash_name)">分享</a-button>
                <a-popconfirm v-if="!isViewer" content="确认删除该数据看板？" @ok="handleDeleteDashboard(d.dash_id)">
                  <a-button size="mini" status="danger" type="text">删除</a-button>
                </a-popconfirm>
              </div>
            </div>
          </div>
          <a-empty v-else description="你还没有创建过数据看板，点击右上角「+ 新建数据看板」开始编排" />
        </template>

        <!-- Tab 3: 分享给我的 -->
        <template v-else>
          <div v-if="filteredSharedDashboards.length > 0 || filteredSharedReports.length > 0" class="asset-grid">
            <div
              v-for="d in filteredSharedDashboards"
              :key="'d_' + d.dash_id"
              class="asset-card"
              @click="openDashboard(d.dash_id)"
            >
              <div class="asset-top">
                <span class="asset-badge dash-badge">共享看板</span>
                <a-tag :color="scopeColor(d.share_scope)" size="small">{{ scopeLabel(d.share_scope) }}</a-tag>
              </div>
              <div class="asset-title">{{ d.dash_name }}</div>
              <div class="asset-meta">
                <span>来自：{{ d.owner_name || '管理员' }}</span>
                <span>{{ formatTime(d.updated_at) }}</span>
              </div>
              <div class="asset-actions" @click.stop>
                <a-button size="mini" type="primary" @click="openDashboard(d.dash_id)">查看看板</a-button>
              </div>
            </div>

            <div
              v-for="r in filteredSharedReports"
              :key="'r_' + r.report_id"
              class="asset-card"
              @click="openReport(r.report_id)"
            >
              <div class="asset-top">
                <span class="asset-badge report-badge">共享探索</span>
                <a-tag :color="scopeColor(r.share_scope)" size="small">{{ scopeLabel(r.share_scope) }}</a-tag>
              </div>
              <div class="asset-title">{{ r.report_name }}</div>
              <div class="asset-meta">
                <span>来自：{{ r.owner_name || '管理员' }}</span>
                <span>{{ formatTime(r.updated_at) }}</span>
              </div>
              <div class="asset-actions" @click.stop>
                <a-button size="mini" type="primary" @click="openReport(r.report_id)">打开分析</a-button>
              </div>
            </div>
          </div>
          <a-empty v-else description="暂无他人分享给你的探索或看板" />
        </template>
      </a-spin>
    </div>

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
const scopeFilter = ref<'ALL_ITEMS' | 'PRIVATE' | 'SHARED'>('ALL_ITEMS')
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

function matchScope(scope: ShareScope) {
  if (scopeFilter.value === 'ALL_ITEMS') return true
  if (scopeFilter.value === 'PRIVATE') return scope === 'PRIVATE'
  return scope === 'USERS' || scope === 'ALL'
}

const filteredMyReports = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return myReports.value.filter(
    (r) => matchScope(r.share_scope) && (!kw || r.report_name.toLowerCase().includes(kw) || r.dset_id.toLowerCase().includes(kw))
  )
})

const filteredMyDashboards = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return myDashboards.value.filter(
    (d) => matchScope(d.share_scope) && (!kw || d.dash_name.toLowerCase().includes(kw))
  )
})

const filteredSharedReports = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return sharedReports.value.filter((r) => !kw || r.report_name.toLowerCase().includes(kw))
})

const filteredSharedDashboards = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return sharedDashboards.value.filter((d) => !kw || d.dash_name.toLowerCase().includes(kw))
})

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

function formatTime(ts?: string) {
  if (!ts) return ''
  return ts.replace('T', ' ').slice(0, 16)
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
    if (res.myReports.length === 0 && res.myDashboards.length > 0) {
      activeTab.value = 'my-dashboards'
    } else if (res.myReports.length === 0 && res.myDashboards.length === 0 && (res.sharedDashboards.length > 0 || res.sharedReports.length > 0)) {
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
  padding: 20px 24px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  background: linear-gradient(135deg, #ffffff 0%, #f5f9ff 100%);
}

.hero-title {
  font-size: 20px;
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
  transition: border-color 0.16s, transform 0.16s, box-shadow 0.16s;
}

.kpi-card:hover,
.kpi-card.kpi-active {
  border-color: #94bfff;
  box-shadow: var(--mini-shadow-md);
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
  padding: 18px 22px 24px;
}

.tabs-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.asset-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(290px, 1fr));
  gap: 14px;
}

.asset-card {
  border: 1px solid var(--mini-border);
  border-radius: 10px;
  padding: 16px;
  background: #ffffff;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 10px;
  transition: border-color 0.16s, box-shadow 0.16s, transform 0.16s;
}

.asset-card:hover {
  border-color: #94bfff;
  box-shadow: var(--mini-shadow-md);
  transform: translateY(-2px);
}

.asset-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.asset-badge {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
}

.report-badge {
  background: #e8f3ff;
  color: #165dff;
}

.dash-badge {
  background: #e8ffea;
  color: #009a29;
}

.asset-title {
  font-size: 15px;
  font-weight: 600;
  color: #1d2129;
  line-height: 1.4;
}

.asset-meta {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--mini-muted);
}

.asset-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px dashed #e5e8ef;
}
</style>
