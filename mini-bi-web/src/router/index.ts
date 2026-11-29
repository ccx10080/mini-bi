import { createRouter, createWebHashHistory } from 'vue-router'
import ExploreView from '@/views/ExploreView.vue'
import DashboardView from '@/views/DashboardView.vue'
import ModelListView from '@/views/ModelListView.vue'
import ModelEditorView from '@/views/ModelEditorView.vue'
import DataSourceView from '@/views/DataSourceView.vue'
import LoginView from '@/views/LoginView.vue'
import PermissionView from '@/views/PermissionView.vue'
import { getSavedUser, getToken } from '@/api/http'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/login', name: 'login', component: LoginView, meta: { public: true } },
    { path: '/', redirect: '/explore' },
    { path: '/explore', name: 'explore', component: ExploreView },
    { path: '/dashboard', name: 'dashboard', component: DashboardView },
    { path: '/models', name: 'models', component: ModelListView },
    { path: '/models/new', name: 'model-new', component: ModelEditorView, meta: { adminOnly: true } },
    { path: '/models/:id', name: 'model-edit', component: ModelEditorView, meta: { adminOnly: true } },
    { path: '/datasources', name: 'datasources', component: DataSourceView, meta: { adminOnly: true } },
    { path: '/permissions', name: 'permissions', component: PermissionView, meta: { adminOnly: true } },
    { path: '/model', redirect: '/models' }
  ]
})

router.beforeEach((to) => {
  const token = getToken()
  if (!to.meta.public && !token) {
    return '/login'
  }
  if (to.path === '/login' && token) {
    return '/explore'
  }
  if (to.meta.adminOnly) {
    const u = getSavedUser()
    if (!u || u.role !== 'ADMIN') {
      return '/explore'
    }
  }
  return true
})

export default router
