import { apiFetch, apiJson } from './http'

export interface HeaderCell {
  desc: string
  value: string
  colSpan: number
  rowSpan: number
  level: number
  nodeId: string
  nodeType: string
  col: string | null
  isCross: boolean
}

export interface DataCell {
  isRow: boolean
  value: string
  rawValue: number | null
  rowSpan: number
  colSpan: number
  level: number
  nodeId: string | null
  nodeType: string | null
  colRef: string | null
  pms: Record<string, string> | null
}

export interface OlapTableResult {
  rowLevel: number
  colLevel: number
  header: HeaderCell[][]
  datas: DataCell[][]
}

export interface TableQueryPayload {
  modelId?: string
  rows: string[]
  cols: string[]
  kpis: string[]
  computes: string[]
  subtotal: boolean
  rowSubtotals?: boolean
  subtotalAggre?: string
  topN?: number | null
  startMonth?: string
  endMonth?: string
  permission?: string
  dimFilters?: Record<string, string[]>
  dimSorts?: Record<string, 'asc' | 'desc'>
}

export interface ChartQueryPayload {
  modelId?: string
  chartType: 'line' | 'column' | 'pie'
  xDim: string
  seriesDim: string
  kpi: string
  startMonth?: string
  endMonth?: string
  permission?: string
  dimFilters?: Record<string, string[]>
}

export interface CacheStats {
  estimatedSize: number
  hitCount: number
  missCount: number
  hitRate: number
}

export interface SavedReportSummary {
  report_id: string
  report_name: string
  dset_id: string
  owner_id?: string
  owner_name?: string
  share_scope?: 'PRIVATE' | 'USERS' | 'ALL'
  is_owner?: boolean
  can_edit?: boolean
  updated_at: string
}

export interface SavedReportDetail extends SavedReportSummary {
  query: Record<string, unknown>
}

function postJson<T>(url: string, body: unknown): Promise<T> {
  return apiJson<T>(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body)
  })
}

export function queryOlapTable(payload: TableQueryPayload) {
  return postJson<{
    ok: boolean
    engine: string
    sql: string
    args: unknown[]
    table: OlapTableResult
  }>('/api/olap/table', payload)
}

export function queryOlapChart(payload: ChartQueryPayload) {
  return postJson<{
    ok: boolean
    engine: string
    sql: string
    args: unknown[]
    chart: Record<string, unknown>
  }>('/api/olap/chart', payload)
}

export function fetchDimValues(modelId: string, colName: string) {
  return apiJson<{ ok: boolean; values: Array<{ value: string; label: string }> }>(
    `/api/olap/dim-values?modelId=${encodeURIComponent(modelId)}&colName=${encodeURIComponent(colName)}`
  )
}

export function queryOlapDetail(payload: {
  modelId: string
  pms: Record<string, string>
  startMonth?: string
  endMonth?: string
  dimFilters?: Record<string, string[]>
  permission?: string
  page: number
  pageSize: number
}) {
  return postJson<{
    ok: boolean
    total: number
    columns: string[]
    columnLabels?: Record<string, string>
    rows: Array<Record<string, unknown>>
    sql: string
    args: unknown[]
  }>('/api/olap/detail', payload)
}

export async function exportOlapCsv(payload: TableQueryPayload, filename = 'mini-bi-export.csv') {
  const resp = await apiFetch('/api/olap/export', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  })
  if (!resp.ok) throw new Error(`导出失败 HTTP ${resp.status}`)
  const blob = await resp.blob()
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.click()
  URL.revokeObjectURL(url)
}

export function fetchCacheStats() {
  return apiJson<{ ok: boolean; stats: CacheStats }>('/api/olap/cache/stats')
}

export function fetchDatasets() {
  return apiJson<{ ok: boolean; datasets: Array<Record<string, string>> }>('/api/olap/datasets')
}

export function listReports() {
  return apiJson<{ ok: boolean; reports: SavedReportSummary[] }>('/api/v1/reports')
}

export function getReport(reportId: string) {
  return apiJson<{ ok: boolean; report: SavedReportDetail }>(`/api/v1/reports/${encodeURIComponent(reportId)}`)
}

export function saveReport(payload: { report_id?: string; report_name: string; dset_id: string; query: unknown }) {
  return postJson<{ ok: boolean; report: SavedReportDetail }>('/api/v1/reports', payload)
}

export function deleteReport(reportId: string) {
  return apiJson<{ ok: boolean; deleted: string }>(`/api/v1/reports/${encodeURIComponent(reportId)}`, {
    method: 'DELETE'
  })
}
