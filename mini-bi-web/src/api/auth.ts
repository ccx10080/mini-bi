import { apiJson, setAuthSession, type AuthUserInfo } from './http'

export interface UserRecord {
  user_id: string
  username: string
  display_name: string
  role: 'ADMIN' | 'ANALYST' | 'VIEWER'
  enabled: boolean
  updated_at?: string
}

export interface RowPermissionRecord {
  perm_id: string
  user_id: string
  username?: string
  display_name?: string
  dset_id: string
  col_name: string
  allowed_values: string
  updated_at?: string
}

export interface ColPermissionRecord {
  col_perm_id: string
  user_id: string
  username?: string
  display_name?: string
  dset_id: string
  col_names: string
  policy: 'HIDE' | 'MASK'
  updated_at?: string
}

export async function loginApi(username: string, password: string) {
  const res = await apiJson<{ ok: boolean; token: string; user: AuthUserInfo }>('/api/v1/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password })
  })
  setAuthSession(res.token, res.user)
  return res
}

export function fetchMe() {
  return apiJson<{ ok: boolean; authenticated: boolean; user?: AuthUserInfo }>('/api/v1/auth/me')
}

export function listUsers() {
  return apiJson<{ ok: boolean; users: UserRecord[] }>('/api/v1/auth/users')
}

export function saveUser(payload: Partial<UserRecord> & { password?: string }) {
  return apiJson<{ ok: boolean; user: UserRecord }>('/api/v1/auth/users', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  })
}

export function deleteUser(userId: string) {
  return apiJson<{ ok: boolean; deleted: string }>(`/api/v1/auth/users/${encodeURIComponent(userId)}`, {
    method: 'DELETE'
  })
}

export function listPermissions() {
  return apiJson<{ ok: boolean; permissions: RowPermissionRecord[] }>('/api/v1/auth/permissions')
}

export function savePermission(payload: Partial<RowPermissionRecord>) {
  return apiJson<{ ok: boolean; permission: RowPermissionRecord }>('/api/v1/auth/permissions', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  })
}

export function deletePermission(permId: string) {
  return apiJson<{ ok: boolean; deleted: string }>(`/api/v1/auth/permissions/${encodeURIComponent(permId)}`, {
    method: 'DELETE'
  })
}

export function listColPermissions() {
  return apiJson<{ ok: boolean; colPermissions: ColPermissionRecord[] }>('/api/v1/auth/col-permissions')
}

export function saveColPermission(payload: Partial<ColPermissionRecord>) {
  return apiJson<{ ok: boolean; colPermission: ColPermissionRecord }>('/api/v1/auth/col-permissions', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  })
}

export function deleteColPermission(colPermId: string) {
  return apiJson<{ ok: boolean; deleted: string }>(`/api/v1/auth/col-permissions/${encodeURIComponent(colPermId)}`, {
    method: 'DELETE'
  })
}
