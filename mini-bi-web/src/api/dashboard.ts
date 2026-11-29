import { apiJson } from './http'

export interface DashboardCardConfig {
  cardId: string
  title: string
  viewType: 'table' | 'chart' | 'kpi'
  span: number
  /** 12 栅格坐标：列起点 (0..11)、行起点 (0..N)、宽度 (3..12)、高度 (3..20) */
  x?: number
  y?: number
  w?: number
  h?: number
  modelId: string
  reportId?: string
  query: Record<string, any>
}

export interface DashboardLayout {
  startMonth?: string
  endMonth?: string
  cards: DashboardCardConfig[]
}

export interface DashboardSummary {
  dash_id: string
  dash_name: string
  owner_id?: string
  owner_name?: string
  share_scope?: 'PRIVATE' | 'USERS' | 'ALL'
  is_owner?: boolean
  can_edit?: boolean
  updated_at: string
}

export interface DashboardDetail extends DashboardSummary {
  layout: DashboardLayout
}

export function listDashboards() {
  return apiJson<{ ok: boolean; dashboards: DashboardSummary[] }>('/api/v1/dashboards')
}

export function getDashboard(dashId: string) {
  return apiJson<{ ok: boolean; dashboard: DashboardDetail }>(`/api/v1/dashboards/${encodeURIComponent(dashId)}`)
}

export function saveDashboard(payload: { dash_id?: string; dash_name: string; layout: DashboardLayout }) {
  return apiJson<{ ok: boolean; dashboard: DashboardDetail }>('/api/v1/dashboards', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  })
}

export function deleteDashboard(dashId: string) {
  return apiJson<{ ok: boolean; deleted: string }>(`/api/v1/dashboards/${encodeURIComponent(dashId)}`, {
    method: 'DELETE'
  })
}
