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
  backdrop-filter: blur(10px);
  border-bottom: 1px solid #dbe7fb;
  position: sticky;
  top: 0;
  z-index: 60;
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
  padding: 7px 16px;
  border-radius: 8px;
  font-size: 14px;
  font-weight: 500;
  color: #4e5969;
  text-decoration: none;
  transition: background-color 0.16s, color 0.16s;
}

.nav-item:hover {
  color: #165dff;
  background: rgba(22, 93, 255, 0.06);
}

.nav-item.active {
  color: #165dff;
  font-weight: 600;
  background: #ffffff;
  box-shadow: 0 1px 3px rgba(22, 93, 255, 0.12);
}

.user-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 4px 10px 4px 5px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.85);
  border: 1px solid #dbe7fb;
  cursor: pointer;
  transition: border-color 0.15s, background-color 0.15s;
}

.user-trigger:hover {
  border-color: #94bfff;
  background: #ffffff;
}

.user-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: #165dff;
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
  color: #1d2129;
}

.main-container {
  flex: 1;
  width: 100%;
  max-width: 1520px;
  margin: 0 auto;
  padding: 18px 22px 28px;
}
</style>
