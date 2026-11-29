import { createRouter, createWebHashHistory } from 'vue-router'
import { getSavedUser, getToken } from '@/api/http'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { public: true } },
    { path: '/', redirect: '/workbench' },
    { path: '/workbench', name: 'workbench', component: () => import('@/views/WorkbenchView.vue') },
    { path: '/explore', name: 'explore', component: () => import('@/views/ExploreView.vue') },
    { path: '/dashboard', name: 'dashboard', component: () => import('@/views/DashboardView.vue') },
    { path: '/models', name: 'models', component: () => import('@/views/ModelListView.vue') },
    { path: '/models/new', name: 'model-new', component: () => import('@/views/ModelEditorView.vue'), meta: { adminOnly: true } },
    { path: '/models/:id', name: 'model-edit', component: () => import('@/views/ModelEditorView.vue'), meta: { adminOnly: true } },
    { path: '/datasources', name: 'datasources', component: () => import('@/views/DataSourceView.vue'), meta: { adminOnly: true } },
    { path: '/permissions', name: 'permissions', component: () => import('@/views/PermissionView.vue'), meta: { adminOnly: true } },
    { path: '/model', redirect: '/models' }
  ]
})

router.beforeEach((to) => {
  const token = getToken()
  if (!to.meta.public && !token) {
    return '/login'
  }
  if (to.path === '/login' && token) {
    return '/workbench'
  }
  if (to.meta.adminOnly) {
    const u = getSavedUser()
    if (!u || u.role !== 'ADMIN') {
      return '/workbench'
    }
  }
  return true
})

export default router
