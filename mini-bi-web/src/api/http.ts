const TOKEN_KEY = 'mini_bi_token'
const USER_KEY = 'mini_bi_user'

export interface AuthUserInfo {
  userId: string
  username: string
  displayName: string
  role: 'ADMIN' | 'ANALYST' | 'VIEWER'
}

export function getToken(): string {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function setAuthSession(token: string, user: AuthUserInfo) {
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(USER_KEY, JSON.stringify(user))
}

export function updateSavedUser(user: AuthUserInfo) {
  localStorage.setItem(USER_KEY, JSON.stringify(user))
}

export function clearAuthSession() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
}

export function getSavedUser(): AuthUserInfo | null {
  const raw = localStorage.getItem(USER_KEY)
  if (!raw) return null
  try {
    return JSON.parse(raw) as AuthUserInfo
  } catch {
    return null
  }
}

export function authHeaders(extra?: HeadersInit): Headers {
  const h = new Headers(extra)
  const token = getToken()
  if (token) {
    h.set('Authorization', `Bearer ${token}`)
  }
  return h
}

let redirectingToLogin = false

export async function apiFetch(url: string, init?: RequestInit): Promise<Response> {
  const resp = await fetch(url, {
    ...init,
    headers: authHeaders(init?.headers)
  })
  if (resp.status === 401) {
    clearAuthSession()
    if (!redirectingToLogin && !window.location.hash.startsWith('#/login')) {
      redirectingToLogin = true
      window.location.hash = '#/login'
      setTimeout(() => {
        redirectingToLogin = false
      }, 1500)
    }
  }
  return resp
}

export async function apiJson<T>(url: string, init?: RequestInit): Promise<T> {
  const resp = await apiFetch(url, init)
  if (resp.status === 401) {
    throw new Error('登录已失效，请重新登录')
  }
  const data = await resp.json()
  if (!resp.ok || data.ok === false) {
    throw new Error(data.error || `HTTP ${resp.status}`)
  }
  return data as T
}
