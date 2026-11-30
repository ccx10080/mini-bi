<template>
  <router-view v-if="isLoginPage" />

  <div v-else class="app-shell">
    <header class="topbar">
      <div class="topbar-inner">
        <div class="topbar-left" @click="router.push('/workbench')">
          <MiniBiLogo />
        </div>

        <nav class="topbar-nav">
          <router-link
            v-for="item in visibleNavItems"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ active: isActive(item.path) }"
          >
            {{ item.label }}
          </router-link>
        </nav>

        <div class="topbar-right">
          <!-- 现代极简 / 经典商务 分段主题切换器 -->
          <div class="theme-segment" role="group" aria-label="视觉风格切换">
            <button
              type="button"
              class="seg-btn"
              :class="{ active: themeStyle === 'modern' }"
              @click="setThemeStyle('modern')"
            >
              现代极简
            </button>
            <button
              type="button"
              class="seg-btn"
              :class="{ active: themeStyle === 'business' }"
              @click="setThemeStyle('business')"
            >
              经典商务
            </button>
          </div>

          <!-- 浅色 / 深色模式一键切换 -->
          <button
            type="button"
            class="mode-toggle-btn"
            :title="colorMode === 'dark' ? '切换为浅色模式' : '切换为深色模式'"
            @click="toggleColorMode"
          >
            <span class="mode-icon">{{ colorMode === 'dark' ? '☀' : '☾' }}</span>
          </button>

          <a-dropdown v-if="currentUser" trigger="click" position="br">
            <div class="user-trigger">
              <span class="user-avatar">{{ currentUser.displayName.slice(0, 1) }}</span>
              <span class="user-name">{{ currentUser.displayName }}</span>
              <a-tag :color="roleTagColor" size="small" bordered>{{ roleLabel }}</a-tag>
            </div>
            <template #content>
              <a-doption @click="router.push('/workbench')">我的工作台</a-doption>
              <a-doption v-if="currentUser.role === 'ADMIN'" @click="router.push('/permissions')">用户与权限管理</a-doption>
              <a-doption @click="handleLogout">切换账号 / 退出登录</a-doption>
            </template>
          </a-dropdown>
        </div>
      </div>
    </header>

    <main class="main-container">
      <router-view v-slot="{ Component }">
        <transition name="page-fade" mode="out-in">
          <component :is="Component" />
        </transition>
      </router-view>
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

const route = useRoute()
const router = useRouter()
const { themeStyle, colorMode, setThemeStyle, toggleColorMode } = useTheme()

const currentUser = ref<AuthUserInfo | null>(getSavedUser())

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

const visibleNavItems = computed(() => {
  const base = [
    { path: '/workbench', label: '我的工作台' },
    { path: '/explore', label: '多维探索' },
    { path: '/dashboard', label: '数据看板' },
    { path: '/models', label: '数据模型' }
  ]
  if (currentUser.value?.role === 'ADMIN') {
    base.push({ path: '/datasources', label: '数据源' })
    base.push({ path: '/permissions', label: '权限管理' })
  }
  return base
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
  flex-direction: column;
}

.topbar {
  height: 56px;
  background: var(--mini-topbar-bg);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid var(--mini-topbar-border);
  position: sticky;
  top: 0;
  z-index: 60;
  transition: background-color 0.2s ease, border-color 0.2s ease;
}

.topbar-inner {
  max-width: 1520px;
  height: 100%;
  margin: 0 auto;
  padding: 0 22px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.topbar-left {
  cursor: pointer;
  flex-shrink: 0;
}

.topbar-nav {
  display: flex;
  align-items: center;
  gap: 6px;
}

.nav-item {
  display: inline-flex;
  align-items: center;
  padding: 7px 15px;
  border-radius: calc(var(--mini-radius) * 0.65);
  font-size: 14px;
  font-weight: 500;
  color: var(--mini-topbar-nav);
  text-decoration: none;
  transition: background-color 0.16s, color 0.16s;
}

.nav-item:hover {
  color: var(--mini-topbar-nav-active-text);
  background: var(--mini-topbar-nav-hover-bg);
}

.nav-item.active {
  color: var(--mini-topbar-nav-active-text);
  font-weight: 600;
  background: var(--mini-topbar-nav-active-bg);
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.12);
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.theme-segment {
  display: inline-flex;
  align-items: center;
  padding: 3px;
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.18);
  border: 1px solid rgba(148, 163, 184, 0.25);
}

.seg-btn {
  border: none;
  background: transparent;
  color: var(--mini-topbar-nav);
  font-size: 12px;
  font-weight: 500;
  padding: 4px 10px;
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
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.2);
}

.mode-toggle-btn {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  border: 1px solid rgba(148, 163, 184, 0.3);
  background: rgba(148, 163, 184, 0.14);
  color: var(--mini-topbar-text);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: all 0.16s ease;
}

.mode-toggle-btn:hover {
  border-color: var(--mini-primary);
  background: var(--mini-topbar-nav-hover-bg);
}

.mode-icon {
  font-size: 14px;
  line-height: 1;
}

.user-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 4px 10px 4px 5px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.12);
  border: 1px solid rgba(148, 163, 184, 0.32);
  cursor: pointer;
  transition: border-color 0.15s, background-color 0.15s;
}

.user-trigger:hover {
  border-color: var(--mini-primary);
  background: rgba(255, 255, 255, 0.2);
}

.user-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: var(--mini-primary);
  color: #ffffff;
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.user-name {
  font-size: 13px;
  font-weight: 500;
  color: var(--mini-topbar-text);
}

.main-container {
  flex: 1;
  width: 100%;
  max-width: 1520px;
  margin: 0 auto;
  padding: 18px 22px 28px;
}
</style>
