import { apiJson } from './http'

export interface DataSourceItem {
  ds_id: string
  ds_name: string
  ds_type: string
  jdbc_url: string
  username?: string
  is_builtin: boolean
}

export interface JoinSpec {
  col: string
  ref: string
  refKey: string
  jtype: string
}

export interface SemanticField {
  tableName: string
  colName: string
  label: string
  dataType?: string
  semanticType: 'dimension' | 'metric'
  dimType: string
  dateFormat: string
  aggre: string
  formatPattern: string
  rate: number
  unit: string
  codeTableName?: string
  codeKeyCol?: string
  codeNameCol?: string
  enabled: boolean
}

export interface SemanticModel {
  dset_id?: string
  dset_name: string
  ds_id: string
  ds_type: string
  master_table: string
  joins: JoinSpec[]
  fields: SemanticField[]
}

export function listDataSources() {
  return apiJson<{ ok: boolean; datasources: DataSourceItem[] }>('/api/v1/datasources')
}

export function saveDataSource(payload: Record<string, unknown>) {
  return apiJson<{ ok: boolean; datasource: DataSourceItem }>('/api/v1/datasources', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  })
}

export function deleteDataSource(dsId: string) {
  return apiJson<{ ok: boolean; deleted: string }>(`/api/v1/datasources/${encodeURIComponent(dsId)}`, {
    method: 'DELETE'
  })
}

export function testDataSource(payload: { jdbc_url: string; username: string; password: string }) {
  return apiJson<{ ok: boolean; result: { connected: boolean; elapsedMs: number; productName: string } }>(
    '/api/v1/datasources/test',
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    }
  )
}

export function listTables(dsId: string) {
  return apiJson<{ ok: boolean; tables: string[] }>(`/api/v1/datasources/${encodeURIComponent(dsId)}/tables`)
}

export function listTableColumns(dsId: string, tableName: string) {
  return apiJson<{ ok: boolean; columns: SemanticField[] }>(
    `/api/v1/datasources/${encodeURIComponent(dsId)}/tables/${encodeURIComponent(tableName)}/columns`
  )
}

export function previewTable(dsId: string, tableName: string, limit = 50) {
  return apiJson<{ ok: boolean; preview: { columns: string[]; rows: Array<Record<string, unknown>> } }>(
    `/api/v1/datasources/${encodeURIComponent(dsId)}/tables/${encodeURIComponent(tableName)}/preview?limit=${limit}`
  )
}

export async function uploadCsvToDuckDb(file: File, tableName: string) {
  const fd = new FormData()
  fd.append('file', file)
  fd.append('tableName', tableName)
  return apiJson<{ ok: boolean; imported: { tableName: string; rowCount: number; columns: SemanticField[] } }>(
    '/api/v1/datasources/duckdb/upload-csv',
    { method: 'POST', body: fd }
  )
}

export function listModels() {
  return apiJson<{ ok: boolean; models: Array<Record<string, string>> }>('/api/v1/models')
}

export function getModel(modelId: string) {
  return apiJson<{ ok: boolean; model: SemanticModel }>(`/api/v1/models/${encodeURIComponent(modelId)}`)
}

export function createModel(model: SemanticModel) {
  return apiJson<{ ok: boolean; model: SemanticModel }>('/api/v1/models', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(model)
  })
}

export function updateModel(modelId: string, model: SemanticModel) {
  return apiJson<{ ok: boolean; model: SemanticModel }>(`/api/v1/models/${encodeURIComponent(modelId)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(model)
  })
}

export function deleteModel(modelId: string) {
  return apiJson<{ ok: boolean; deleted: string }>(`/api/v1/models/${encodeURIComponent(modelId)}`, {
    method: 'DELETE'
  })
}
