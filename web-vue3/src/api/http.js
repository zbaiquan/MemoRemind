/**
 * 统一的 HTTP 客户端
 * - 默认同源（开发环境由 Vite 代理到 FastAPI，生产环境由 Nginx 反代）
 * - 始终带 Cookie（后端以 session_token cookie 做鉴权）
 * - 若本地存有 token，同时带上 Authorization: Bearer <token> 作为兜底
 */

const BASE = import.meta.env.VITE_API_BASE || ''
const TOKEN_KEY = 'memoremind_token'

export function getToken() {
  try {
    return localStorage.getItem(TOKEN_KEY) || ''
  } catch {
    return ''
  }
}

export function setToken(token) {
  try {
    if (token) localStorage.setItem(TOKEN_KEY, token)
    else localStorage.removeItem(TOKEN_KEY)
  } catch {
    /* 忽略隐私模式下的写入异常 */
  }
}

export class ApiError extends Error {
  constructor(message, status, payload) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.payload = payload
  }
}

function buildHeaders(extra = {}) {
  const headers = { Accept: 'application/json', ...extra }
  const token = getToken()
  if (token) headers.Authorization = `Bearer ${token}`
  return headers
}

/**
 * @param {string} path 请求路径
 * @param {object} options
 *   - method: HTTP 方法，默认 GET
 *   - form: FormData 实例（表单提交）
 *   - json: 普通对象（JSON 提交）
 *   - params: 查询参数对象
 *   - raw: 完整 Response（不做 JSON 解析）
 */
export async function request(path, options = {}) {
  const { method = 'GET', form, json, params, raw } = options

  let url = `${BASE}${path}`
  if (params) {
    const qs = new URLSearchParams()
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') qs.append(k, v)
    })
    const s = qs.toString()
    if (s) url += `?${s}`
  }

  const init = {
    method,
    credentials: 'include',
    headers: buildHeaders(),
  }
  if (form) {
    init.body = form
  } else if (json !== undefined) {
    init.headers['Content-Type'] = 'application/json'
    init.body = JSON.stringify(json)
  }

  let resp
  try {
    resp = await fetch(url, init)
  } catch (e) {
    throw new ApiError(`网络请求失败：${e.message}`, 0, null)
  }

  if (raw) return resp

  let data = null
  const text = await resp.text()
  if (text) {
    try {
      data = JSON.parse(text)
    } catch {
      data = { detail: text }
    }
  }

  if (!resp.ok) {
    const detail = data?.detail || data?.error || `请求失败（HTTP ${resp.status}）`
    throw new ApiError(detail, resp.status, data)
  }

  return data
}

export const api = {
  // ---- 认证 ----
  // 认证接口走 /auth/* 前缀（Vite / Nginx 反向代理到后端 /login、/register、/logout），
  // 避免与前端自身的 /login、/register 路由冲突。
  login: (username, password) => {
    const fd = new FormData()
    fd.append('username', username)
    fd.append('password', password)
    return request('/auth/login', { method: 'POST', form: fd })
  },
  register: (username, email, password) => {
    const fd = new FormData()
    fd.append('username', username)
    fd.append('email', email)
    fd.append('password', password)
    return request('/auth/register', { method: 'POST', form: fd })
  },
  logout: () => request('/auth/logout', { method: 'POST' }),
  verifyEmail: (token) => request('/auth/verify-email', { params: { token } }),
  me: () => request('/api/auth/me'),
  authConfig: () => request('/api/auth/config'),

  // ---- 提醒任务 ----
  parseReminder: (text) => {
    const fd = new FormData()
    fd.append('text', text)
    return request('/api/reminders/parse', { method: 'POST', form: fd })
  },
  createRemindersBatch: (tasks, originalText) =>
    request('/api/reminders/batch', { method: 'POST', json: { tasks, original_text: originalText } }),
  listReminders: (params) => request('/api/reminders', { params }),
  getReminder: (id) => request(`/api/reminders/${id}`),
  updateReminder: (id, fields) => {
    const fd = new FormData()
    Object.entries(fields).forEach(([k, v]) => {
      if (v !== undefined && v !== null) fd.append(k, v)
    })
    return request(`/api/reminders/${id}`, { method: 'PUT', form: fd })
  },
  cancelReminder: (id) => request(`/api/reminders/${id}/cancel`, { method: 'POST' }),
  deleteReminder: (id) => request(`/api/reminders/${id}`, { method: 'DELETE' }),
  reminderLogs: (id) => request(`/api/reminders/${id}/logs`),

  // ---- 时间线 ----
  parseTimeline: (text) => {
    const fd = new FormData()
    fd.append('text', text)
    return request('/api/timeline/parse', { method: 'POST', form: fd })
  },
  createTimelineBatch: (events, originalText) =>
    request('/api/timeline/batch', { method: 'POST', json: { events, original_text: originalText } }),
  listTimeline: (params) => request('/api/timeline', { params }),
  getTimeline: (id) => request(`/api/timeline/${id}`),
  updateTimeline: (id, fields) => {
    const fd = new FormData()
    Object.entries(fields).forEach(([k, v]) => {
      if (v !== undefined && v !== null) fd.append(k, v)
    })
    return request(`/api/timeline/${id}`, { method: 'PUT', form: fd })
  },
  deleteTimeline: (id) => request(`/api/timeline/${id}`, { method: 'DELETE' }),

  // ---- 配置 ----
  getMyConfig: () => request('/api/config/my'),
  getPlatformConfig: () => request('/api/config'),
  saveConfig: (formData) => request('/api/config', { method: 'POST', form: formData }),
  testWebhook: () => request('/api/config/webhook/test', { method: 'POST' }),
  testSmtp: () => request('/api/config/smtp/test', { method: 'POST' }),

  // ---- 管理员 ----
  listUsers: () => request('/api/admin/users'),
  createUser: (payload) => request('/api/admin/users', { method: 'POST', json: payload }),
  toggleUserActive: (id) => request(`/api/admin/users/${id}/active`, { method: 'PUT' }),
  toggleUserAdmin: (id) => request(`/api/admin/users/${id}/admin`, { method: 'PUT' }),
  resetUserPassword: (id, newPassword) =>
    request(`/api/admin/users/${id}/password`, { method: 'PUT', json: { new_password: newPassword } }),
  deleteUser: (id) => request(`/api/admin/users/${id}`, { method: 'DELETE' }),

  // ---- App 更新策略（免登录只读）----
  appVersionPolicy: () => request('/api/app/version'),
}
