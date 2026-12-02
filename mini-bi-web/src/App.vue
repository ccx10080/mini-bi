<template>
  <router-view v-if="isLoginPage" />

  <div v-else class="app-shell">
    <!-- 左侧可折叠分组侧边栏（Power BI 风格：分析空间 + 数据治理） -->
    <aside class="sidebar" :class="{ 'is-collapsed': collapsed }">
      <!-- 顶部品牌与折叠按钮 -->
      <div class="sidebar-hdr">
        <div class="brand-click" @click="router.push('/workbench')">
          <MiniBiLogo :compact="collapsed" />
        </div>
        <button
          type="button"
          class="collapse-btn"
          :title="collapsed ? '展开侧边栏' : '收起为窄栏'"
          @click="toggleCollapsed"
        >
          <svg viewBox="0 0 16 16" width="14" height="14" fill="none" aria-hidden="true">
            <path
              v-if="collapsed"
              d="M6 3.5L10.5 8L6 12.5"
              stroke="currentColor"
              stroke-width="1.6"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
            <path
              v-else
              d="M10 3.5L5.5 8L10 12.5"
              stroke="currentColor"
              stroke-width="1.6"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
          </svg>
        </button>
      </div>

      <!-- 中部导航分组 -->
      <nav class="sidebar-nav">
        <div class="nav-group">
          <div v-if="!collapsed" class="nav-group-title">分析空间</div>
          <div v-else class="nav-group-divider" />

          <a-tooltip
            v-for="item in analysisNavItems"
            :key="item.path"
            :content="item.label"
            position="right"
            :disabled="!collapsed"
          >
            <router-link
              :to="item.path"
              class="side-item"
              :class="{ active: isActive(item.path) }"
            >
              <span class="side-icon" aria-hidden="true">
                <!-- 工作台 -->
                <svg v-if="item.icon === 'workbench'" viewBox="0 0 20 20" width="18" height="18" fill="none">
                  <rect x="2.5" y="2.5" width="6" height="6" rx="1.5" stroke="currentColor" stroke-width="1.6" />
                  <rect x="11.5" y="2.5" width="6" height="6" rx="1.5" stroke="currentColor" stroke-width="1.6" />
                  <rect x="2.5" y="11.5" width="6" height="6" rx="1.5" stroke="currentColor" stroke-width="1.6" />
                  <rect x="11.5" y="11.5" width="6" height="6" rx="1.5" stroke="currentColor" stroke-width="1.6" />
                </svg>
                <!-- 多维探索 -->
                <svg v-else-if="item.icon === 'explore'" viewBox="0 0 20 20" width="18" height="18" fill="none">
                  <rect x="2.5" y="3" width="15" height="14" rx="2" stroke="currentColor" stroke-width="1.6" />
                  <path d="M2.5 8H17.5M8 8V17" stroke="currentColor" stroke-width="1.6" />
                </svg>
                <!-- 数据看板 -->
                <svg v-else viewBox="0 0 20 20" width="18" height="18" fill="none">
                  <path d="M3 16.5H17" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
                  <rect x="4" y="10" width="2.8" height="6.5" rx="0.8" fill="currentColor" />
                  <rect x="8.6" y="6.5" width="2.8" height="10" rx="0.8" fill="currentColor" />
                  <rect x="13.2" y="3.5" width="2.8" height="13" rx="0.8" fill="currentColor" />
                </svg>
              </span>
              <span v-if="!collapsed" class="side-label">{{ item.label }}</span>
            </router-link>
          </a-tooltip>
        </div>

        <div class="nav-group">
          <div v-if="!collapsed" class="nav-group-title">数据治理</div>
          <div v-else class="nav-group-divider" />

          <a-tooltip
            v-for="item in governanceNavItems"
            :key="item.path"
            :content="item.label"
            position="right"
            :disabled="!collapsed"
          >
            <router-link
              :to="item.path"
              class="side-item"
              :class="{ active: isActive(item.path) }"
            >
              <span class="side-icon" aria-hidden="true">
                <!-- 数据模型 -->
                <svg v-if="item.icon === 'models'" viewBox="0 0 20 20" width="18" height="18" fill="none">
                  <path d="M10 2.5L17.5 6.5L10 10.5L2.5 6.5L10 2.5Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" />
                  <path d="M2.5 10.5L10 14.5L17.5 10.5" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
                  <path d="M2.5 14L10 18L17.5 14" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
                </svg>
                <!-- 数据源 -->
                <svg v-else-if="item.icon === 'datasources'" viewBox="0 0 20 20" width="18" height="18" fill="none">
                  <ellipse cx="10" cy="5" rx="6.5" ry="2.5" stroke="currentColor" stroke-width="1.6" />
                  <path d="M3.5 5V15C3.5 16.38 6.41 17.5 10 17.5C13.59 17.5 16.5 16.38 16.5 15V5" stroke="currentColor" stroke-width="1.6" />
                  <path d="M3.5 10C3.5 11.38 6.41 12.5 10 12.5C13.59 12.5 16.5 11.38 16.5 10" stroke="currentColor" stroke-width="1.6" />
                </svg>
                <!-- 权限管理 -->
                <svg v-else viewBox="0 0 20 20" width="18" height="18" fill="none">
                  <path d="M10 2.5L16.5 5.2V9.8C16.5 13.7 13.7 16.7 10 17.8C6.3 16.7 3.5 13.7 3.5 9.8V5.2L10 2.5Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" />
                  <path d="M7.5 10.2L9.2 11.9L12.8 8.3" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
                </svg>
              </span>
              <span v-if="!collapsed" class="side-label">{{ item.label }}</span>
            </router-link>
          </a-tooltip>
        </div>
      </nav>

      <!-- 左下角：双主题风格切换 + 明暗模式 + 用户账号 -->
      <div class="sidebar-footer">
        <div v-if="!collapsed" class="footer-controls">
          <div class="theme-segment" role="group" aria-label="视觉风格切换">
            <button
              type="button"
              class="seg-btn"
              :class="{ active: themeStyle === 'modern' }"
              title="现代极简风格"
              @click="setThemeStyle('modern')"
            >
              极简
            </button>
            <button
              type="button"
              class="seg-btn"
              :class="{ active: themeStyle === 'business' }"
              title="经典商务风格"
              @click="setThemeStyle('business')"
            >
              商务
            </button>
          </div>

          <button
            type="button"
            class="icon-ctl-btn"
            :title="colorMode === 'dark' ? '切换为浅色模式' : '切换为深色模式'"
            @click="toggleColorMode"
          >
            {{ colorMode === 'dark' ? '☀' : '☾' }}
          </button>
        </div>

        <div v-else class="footer-controls-compact">
          <a-tooltip :content="themeStyle === 'modern' ? '当前：现代极简（点击切商务）' : '当前：经典商务（点击切极简）'" position="right">
            <button
              type="button"
              class="icon-ctl-btn"
              @click="setThemeStyle(themeStyle === 'modern' ? 'business' : 'modern')"
            >
              {{ themeStyle === 'modern' ? '简' : '商' }}
            </button>
          </a-tooltip>

          <a-tooltip :content="colorMode === 'dark' ? '切换为浅色模式' : '切换为深色模式'" position="right">
            <button type="button" class="icon-ctl-btn" @click="toggleColorMode">
              {{ colorMode === 'dark' ? '☀' : '☾' }}
            </button>
          </a-tooltip>
        </div>

        <a-dropdown v-if="currentUser" trigger="click" position="tr">
          <div class="user-card" :class="{ 'is-compact': collapsed }" :title="currentUser.displayName">
            <span class="user-avatar">{{ currentUser.displayName.slice(0, 1) }}</span>
            <div v-if="!collapsed" class="user-meta">
              <div class="user-name">{{ currentUser.displayName }}</div>
              <div class="user-role">{{ roleLabel }}</div>
            </div>
          </div>
          <template #content>
            <div class="user-menu-hdr">
              <span class="user-menu-name">{{ currentUser.displayName }}</span>
              <a-tag :color="roleTagColor" size="small" bordered>{{ roleLabel }}</a-tag>
            </div>
            <a-doption @click="router.push('/workbench')">我的工作台</a-doption>
            <a-doption v-if="currentUser.role === 'ADMIN'" @click="router.push('/permissions')">用户与权限管理</a-doption>
            <a-doption @click="handleLogout">切换账号 / 退出登录</a-doption>
          </template>
        </a-dropdown>
      </div>
    </aside>

    <!-- 右侧全高主画布 -->
    <main class="main-container">
      <div class="main-inner">
        <router-view v-slot="{ Component }">
          <transition name="page-fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import MiniBiLogo from '@/components/MiniBiLogo.vue'
import { fetchMe } from '@/api/auth'
import { clearAuthSession, getSavedUser, getToken, updateSavedUser, type AuthUserInfo } from '@/api/http'
import { useTheme } from '@/composables/useTheme'

const COLLAPSE_KEY = 'mini_bi_sidebar_collapsed'

const route = useRoute()
const router = useRouter()
const { themeStyle, colorMode, setThemeStyle, toggleColorMode } = useTheme()

const currentUser = ref<AuthUserInfo | null>(getSavedUser())
const collapsed = ref<boolean>(
  typeof window !== 'undefined' && window.localStorage.getItem(COLLAPSE_KEY) === '1'
)

function toggleCollapsed() {
  collapsed.value = !collapsed.value
  if (typeof window !== 'undefined') {
    window.localStorage.setItem(COLLAPSE_KEY, collapsed.value ? '1' : '0')
  }
}

async function syncCurrentUser() {
  if (!getToken()) {
    currentUser.value = null
    return
  }
  try {
    const res = await fetchMe()
    if (res.authenticated && res.user) {
      updateSavedUser(res.user)
      currentUser.value = res.user
    } else {
      clearAuthSession()
      currentUser.value = null
      if (route.path !== '/login') router.replace('/login')
    }
  } catch {
    currentUser.value = getSavedUser()
  }
}

watch(
  () => route.fullPath,
  () => {
    currentUser.value = getSavedUser()
  }
)

onMounted(syncCurrentUser)

const isLoginPage = computed(() => route.path === '/login')

const analysisNavItems = [
  { path: '/workbench', label: '工作台', icon: 'workbench' },
  { path: '/explore', label: '多维探索', icon: 'explore' },
  { path: '/dashboard', label: '数据看板', icon: 'dashboard' }
]

const governanceNavItems = computed(() => {
  const items = [
    { path: '/models', label: '数据模型', icon: 'models' }
  ]
  if (currentUser.value?.role === 'ADMIN') {
    items.push({ path: '/datasources', label: '数据源', icon: 'datasources' })
    items.push({ path: '/permissions', label: '权限管理', icon: 'permissions' })
  }
  return items
})

const roleTagColor = computed(() => {
  const r = currentUser.value?.role
  if (r === 'ADMIN') return 'red'
  if (r === 'ANALYST') return 'arcoblue'
  return 'green'
})

const roleLabel = computed(() => {
  const r = currentUser.value?.role
  if (r === 'ADMIN') return '管理员'
  if (r === 'ANALYST') return '分析师'
  return '只读'
})

function isActive(path: string) {
  return route.path === path || route.path.startsWith(path + '/')
}

function handleLogout() {
  clearAuthSession()
  currentUser.value = null
  router.replace('/login')
}
</script>

<style scoped>
.app-shell {
  min-height: 100vh;
  display: flex;
  flex-direction: row;
  align-items: stretch;
}

.sidebar {
  width: 214px;
  flex-shrink: 0;
  height: 100vh;
  position: sticky;
  top: 0;
  z-index: 60;
  display: flex;
  flex-direction: column;
  background: var(--mini-topbar-bg);
  backdrop-filter: blur(14px);
  border-right: 1px solid var(--mini-topbar-border);
  transition: width 0.2s ease, background-color 0.2s ease, border-color 0.2s ease;
  overflow: hidden;
}

.sidebar.is-collapsed {
  width: 60px;
}

.sidebar-hdr {
  height: 54px;
  padding: 0 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  border-bottom: 1px solid var(--mini-topbar-border);
  flex-shrink: 0;
}

.sidebar.is-collapsed .sidebar-hdr {
  flex-direction: column;
  height: auto;
  padding: 12px 6px 10px;
  gap: 8px;
}

.brand-click {
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  min-width: 0;
}

.collapse-btn {
  width: 26px;
  height: 26px;
  border-radius: 6px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--mini-topbar-nav);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex-shrink: 0;
  transition: background-color 0.15s, color 0.15s;
}

.collapse-btn:hover {
  background: var(--mini-topbar-nav-hover-bg);
  color: var(--mini-topbar-text);
}

.sidebar-nav {
  flex: 1;
  padding: 12px 10px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  overflow-y: auto;
}

.sidebar.is-collapsed .sidebar-nav {
  padding: 12px 8px;
  align-items: center;
}

.nav-group {
  display: flex;
  flex-direction: column;
  gap: 4px;
  width: 100%;
}

.nav-group-title {
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.5px;
  color: var(--mini-topbar-nav);
  opacity: 0.72;
  padding: 0 10px 4px;
  user-select: none;
}

.nav-group-divider {
  height: 1px;
  width: 24px;
  margin: 2px auto 6px;
  background: var(--mini-topbar-border);
}

.side-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 11px;
  border-radius: calc(var(--mini-radius) * 0.6);
  color: var(--mini-topbar-nav);
  text-decoration: none;
  font-size: 14px;
  font-weight: 500;
  white-space: nowrap;
  transition: background-color 0.15s, color 0.15s, box-shadow 0.15s;
}

.sidebar.is-collapsed .side-item {
  justify-content: center;
  padding: 10px 0;
  width: 42px;
  margin: 0 auto;
}

.side-item:hover {
  background: var(--mini-topbar-nav-hover-bg);
  color: var(--mini-topbar-nav-active-text);
}

.side-item.active {
  background: var(--mini-topbar-nav-active-bg);
  color: var(--mini-topbar-nav-active-text);
  font-weight: 600;
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.12);
}

.side-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.side-label {
  overflow: hidden;
  text-overflow: ellipsis;
}

.sidebar-footer {
  padding: 10px 10px 12px;
  border-top: 1px solid var(--mini-topbar-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
  flex-shrink: 0;
}

.footer-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.footer-controls-compact {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.theme-segment {
  flex: 1;
  display: inline-flex;
  align-items: center;
  padding: 2px;
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.18);
  border: 1px solid rgba(148, 163, 184, 0.24);
}

.seg-btn {
  flex: 1;
  border: none;
  background: transparent;
  color: var(--mini-topbar-nav);
  font-size: 12px;
  font-weight: 500;
  padding: 3px 6px;
  border-radius: 999px;
  cursor: pointer;
  transition: all 0.16s ease;
  white-space: nowrap;
}

.seg-btn:hover {
  color: var(--mini-topbar-text);
}

.seg-btn.active {
  background: var(--mini-primary);
  color: #ffffff;
  font-weight: 600;
}

.icon-ctl-btn {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  border: 1px solid rgba(148, 163, 184, 0.3);
  background: rgba(148, 163, 184, 0.14);
  color: var(--mini-topbar-text);
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex-shrink: 0;
  transition: all 0.15s ease;
}

.icon-ctl-btn:hover {
  border-color: var(--mini-primary);
  background: var(--mini-topbar-nav-hover-bg);
}

.user-card {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 6px 8px;
  border-radius: calc(var(--mini-radius) * 0.6);
  background: rgba(148, 163, 184, 0.12);
  border: 1px solid rgba(148, 163, 184, 0.22);
  cursor: pointer;
  transition: border-color 0.15s, background-color 0.15s;
}

.user-card.is-compact {
  justify-content: center;
  padding: 4px;
  border-radius: 50%;
  width: 36px;
  height: 36px;
  margin: 0 auto;
}

.user-card:hover {
  border-color: var(--mini-primary);
  background: rgba(148, 163, 184, 0.2);
}

.user-avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--mini-primary);
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.user-meta {
  min-width: 0;
  flex: 1;
}

.user-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--mini-topbar-text);
  line-height: 1.25;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.user-role {
  font-size: 11px;
  color: var(--mini-topbar-nav);
  opacity: 0.85;
}

.user-menu-hdr {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 6px 12px 8px;
  border-bottom: 1px solid var(--mini-border);
  margin-bottom: 4px;
}

.user-menu-name {
  font-size: 13px;
  font-weight: 600;
}

.main-container {
  flex: 1;
  min-width: 0;
  min-height: 100vh;
}

.main-inner {
  max-width: 1560px;
  margin: 0 auto;
  padding: 16px 20px 28px;
}
</style>
