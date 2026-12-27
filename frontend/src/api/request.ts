/**
 * API 请求封装：fetch + Result 信封解包 + Wujie token 注入
 *
 * 契约 §11：业务错误一律 HTTP 200 + Result.code=1xxxx（未支持能力=50101），
 * 因此成功与否只看 Result.code（200/0 视为成功），绝不按 HTTP 状态码判断业务结果。
 */
import { GAME_CODE } from '@/stores/plugin'

/** 契约：前缀固定 /api/plugin/{gameCode}/ */
const API_BASE = `/api/plugin/${GAME_CODE}`

export interface ApiEnvelope<T> {
  code: number
  message?: string
  data?: T
  timestamp?: number
}

/** 带业务码的请求错误：code 为 Result.code（网络/解析失败时为 -1 或 HTTP 状态码） */
export class ApiError extends Error {
  readonly code: number
  readonly data?: unknown

  constructor(code: number, message: string, data?: unknown) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.data = data
  }
}

/** 获取鉴权 Token：优先 Wujie props，其次 localStorage（与主前端同源共享） */
function getAuthToken(): string | null {
  try {
    const props = (window as any)?.$wujie?.props
    const wujieToken = props?.auth?.token || props?.token
    if (typeof wujieToken === 'string' && wujieToken) {
      return wujieToken
    }
  } catch {
    /* ignore */
  }
  try {
    return localStorage.getItem('token')
  } catch {
    return null
  }
}

async function request<T>(url: string, options?: RequestInit): Promise<T> {
  const token = getAuthToken()
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    ...((options?.headers as Record<string, string>) || {})
  }
  if (token && !headers['Authorization']) {
    headers['Authorization'] = `Bearer ${token}`
  }

  let response: Response
  try {
    response = await fetch(`${API_BASE}${url}`, { headers, ...options })
  } catch (e) {
    throw new ApiError(-1, `网络请求失败：${e instanceof Error ? e.message : String(e)}`)
  }

  if (!response.ok) {
    // 非 2xx 通常是网关/鉴权层错误；若响应体仍是 Result 信封，则优先采用信封里的 code/message
    let body: ApiEnvelope<T> | null = null
    try {
      body = (await response.json()) as ApiEnvelope<T>
    } catch {
      /* 非 JSON 错误体，忽略 */
    }
    if (body && typeof body.code === 'number' && body.code !== 200 && body.code !== 0) {
      throw new ApiError(body.code, body.message || `请求失败（HTTP ${response.status}）`, body.data)
    }
    throw new ApiError(response.status, body?.message || `HTTP ${response.status}`, body?.data)
  }

  let result: ApiEnvelope<T>
  try {
    result = (await response.json()) as ApiEnvelope<T>
  } catch {
    throw new ApiError(-1, '响应不是合法的 JSON')
  }

  // 成功码：Result.success → 200（兼容 0）；其余全部按业务错误抛出
  if (result.code === 200 || result.code === 0) {
    return result.data as T
  }
  throw new ApiError(
    typeof result.code === 'number' ? result.code : -1,
    result.message || '请求失败',
    result.data
  )
}

function toQueryString(params?: Record<string, any>): string {
  if (!params) return ''
  const entries = Object.entries(params).filter(
    ([, value]) => value !== undefined && value !== null && value !== ''
  )
  if (!entries.length) return ''
  return (
    '?' +
    new URLSearchParams(entries.map(([key, value]) => [key, String(value)])).toString()
  )
}

/** GET：undefined/null/'' 参数会被跳过，避免序列化成 "undefined" */
export function get<T>(url: string, params?: Record<string, any>): Promise<T> {
  return request<T>(`${url}${toQueryString(params)}`)
}

export function post<T>(url: string, data?: any): Promise<T> {
  return request<T>(url, {
    method: 'POST',
    body: data !== undefined ? JSON.stringify(data) : undefined
  })
}

export function put<T>(url: string, data?: any): Promise<T> {
  return request<T>(url, {
    method: 'PUT',
    body: data !== undefined ? JSON.stringify(data) : undefined
  })
}

export function del<T>(url: string, params?: Record<string, any>): Promise<T> {
  return request<T>(`${url}${toQueryString(params)}`, { method: 'DELETE' })
}

export const api = { get, post, put, delete: del }
export default api
