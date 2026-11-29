<template>
  <router-view v-if="isLoginPage" />

  <div v-else class="app-shell">
    <header class="topbar">
      <div class="topbar-inner">
        <div class="topbar-left" @click="router.push('/explore')">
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
          <a-space size="small">
            <a-tag v-if="currentUser" :color="roleTagColor" size="small" bordered>
              {{ currentUser.displayName }} · {{ currentUser.role }}
            </a-tag>
            <a-button size="mini" type="text" @click="handleLogout">切换 / 退出</a-button>
          </a-space>
        </div>
      </div>
    </header>

    <main class="main-container">
      <router-view />
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import MiniBiLogo from '@/components/MiniBiLogo.vue'
import { fetchMe } from '@/api/auth'
import { clearAuthSession, getSavedUser, getToken, updateSavedUser, type AuthUserInfo } from '@/api/http'

const route = useRoute()
const router = useRouter()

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
  height: 54px;
  background: var(--mini-topbar-bg);
  border-bottom: 1px solid #dbe7fb;
  position: sticky;
  top: 0;
  z-index: 50;
}

.topbar-inner {
  max-width: 1480px;
  height: 100%;
  margin: 0 auto;
  padding: 0 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.topbar-left {
  cursor: pointer;
}

.topbar-nav {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 100%;
}

.nav-item {
  height: 100%;
  display: inline-flex;
  align-items: center;
  padding: 0 18px;
  font-size: 14px;
  font-weight: 500;
  color: #4e5969;
  text-decoration: none;
  border-bottom: 2px solid transparent;
  transition: color 0.15s, border-color 0.15s;
}

.nav-item:hover {
  color: #165dff;
}

.nav-item.active {
  color: #165dff;
  font-weight: 600;
  border-bottom-color: #165dff;
}

.main-container {
  flex: 1;
  width: 100%;
  max-width: 1480px;
  margin: 0 auto;
  padding: 16px 20px 24px;
}
</style>
