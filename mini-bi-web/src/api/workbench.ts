import { apiJson } from './http'

export type ShareScope = 'PRIVATE' | 'USERS' | 'ALL'
export type AssetType = 'REPORT' | 'DASHBOARD'

export interface WorkbenchReportItem {
  report_id: string
  report_name: string
  dset_id: string
  owner_id: string
  owner_name?: string
  share_scope: ShareScope
  is_owner: boolean
  can_edit: boolean
  updated_at: string
}

export interface WorkbenchDashboardItem {
  dash_id: string
  dash_name: string
  owner_id: string
  owner_name?: string
  share_scope: ShareScope
  is_owner: boolean
  can_edit: boolean
  updated_at: string
}

export interface WorkbenchOverview {
  ok: boolean
  stats: {
    myReportCount: number
    myDashboardCount: number
    sharedReportCount: number
    sharedDashboardCount: number
  }
  myReports: WorkbenchReportItem[]
  sharedReports: WorkbenchReportItem[]
  myDashboards: WorkbenchDashboardItem[]
  sharedDashboards: WorkbenchDashboardItem[]
}

export interface ShareableUser {
  user_id: string
  username: string
  display_name: string
  role: string
}

export interface AssetShareSettings {
  assetType: AssetType
  assetId: string
  ownerId: string
  shareScope: ShareScope
  targetUsers: string[]
}

export function fetchWorkbench() {
  return apiJson<WorkbenchOverview>('/api/v1/workbench')
}

export function listShareableUsers() {
  return apiJson<{ ok: boolean; users: ShareableUser[] }>('/api/v1/workbench/users')
}

export function getAssetShares(assetType: AssetType, assetId: string) {
  return apiJson<{ ok: boolean; share: AssetShareSettings }>(
    `/api/v1/workbench/shares?assetType=${encodeURIComponent(assetType)}&assetId=${encodeURIComponent(assetId)}`
  )
}

export function saveAssetShares(payload: {
  assetType: AssetType
  assetId: string
  shareScope: ShareScope
  targetUsers: string[]
}) {
  return apiJson<{ ok: boolean; share: AssetShareSettings }>('/api/v1/workbench/shares', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  })
}
