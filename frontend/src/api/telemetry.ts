/** 后端统一响应结构 */
export interface ApiResponse<T> {
  code: number
  msg: string
  data: T
}

export interface DeviceItem {
  deviceId: string
  name: string
  location: string
  status: 'online' | 'offline'
  lastSeen: string | null
}

export interface DeviceLatest extends DeviceItem {
  stale: boolean
  temperature: number | null
  humidity: number | null
  recordedAt: string | null
  prevTemperature: number | null
  prevHumidity: number | null
}

export interface TelemetryRecord {
  id: number
  deviceId: string
  temperature: number
  humidity: number
  recordedAt: string
  createdAt: string
}

export interface DailyStats {
  deviceId: string
  date: string
  sampleCount: number
  maxTemperature: number | null
  minTemperature: number | null
  avgTemperature: number | null
  maxHumidity: number | null
  minHumidity: number | null
  avgHumidity: number | null
  todayAlertCount: number
  unresolvedAlertCount: number
}

export interface SystemStatus {
  mqttConnected: boolean
  mqttBroker: string
  mqttTopic: string
  redisConnected: boolean
  serverTime: string
}

export type AlertStatus = 'TRIGGERED' | 'ACKED' | 'RESOLVED'
export type AlertLevel = 'warning' | 'critical'

export interface AlertItem {
  id: number
  deviceId: string
  metric: 'temperature' | 'humidity'
  value: number
  threshold: number
  level: AlertLevel
  message: string
  status: AlertStatus
  triggeredAt: string
  resolvedAt: string | null
  createdAt: string
}

export interface AlertStats {
  deviceId: string | null
  date: string
  todayCount: number
  unresolvedCount: number
  triggeredCount: number
  ackedCount: number
}

export interface DeviceCreatePayload {
  deviceId: string
  name: string
  location: string
}

export interface DeviceUpdatePayload {
  name: string
  location: string
}

export type AnomalyMethod = 'THREE_SIGMA' | 'ISOLATION_FOREST' | 'BOTH'

export interface AnomalyRecord {
  grade: '优先复核' | '观察'
  id: number
  telemetryId: number | null
  deviceId: string
  metric: 'temperature' | 'humidity' | 'temp_humidity'
  method: AnomalyMethod
  temperature: number
  humidity: number
  zScore: number | null
  iforestScore: number | null
  reason: string
  recordedAt: string
  detectedAt: string
}

export interface PageResult<T> {
  records: T[]
  total: number
  page: number
  size: number
  totalPages: number
}

export interface AnomalyStats {
  deviceId: string | null
  date: string
  totalCount: number
  todayCount: number
  threeSigmaCount: number
  isolationForestCount: number
  bothCount: number
  latestAnomalyAt: string | null
  windowSize: number
  minSamples: number
}

export interface QaResponse {
  question: string
  matched: boolean
  hasData: boolean
  intent: string
  answer: string
  data: unknown
  supportedExamples: string[]
}

export interface Session {
  user: string
  admin: boolean
}

export interface AuditItem {
  actor: string
  actionName: string
  resourcePath: string
  resultCode: number
  performedAt: string
}

export interface Limits {
  tempMin: number
  tempMax: number
  humMin: number
  humMax: number
}

interface Thresholds {
  custom: boolean
  limits: Limits
}

type Params = Record<string, string | number>
const device = (id: string) => '/devices/' + encodeURIComponent(id)
const query = (params: Params) => new URLSearchParams(
  Object.entries(params).filter(([, value]) => value !== '').map(([key, value]) => [key, String(value)])
).toString()

export class Unauthorized extends Error {}

// 并发轮询中较迟返回的旧 401 不能注销刚建立的新会话。
let sessionVersion = 0

async function request<T>(url: string, method = 'GET', body?: unknown, binary = false): Promise<T> {
  const version = sessionVersion
  const abort = new AbortController()
  const timer = window.setTimeout(() => abort.abort(), binary ? 30000 : 10000)
  try {
    const response = await fetch('/api' + url, {
      method,
      headers: {
        'X-Requested-With': 'XMLHttpRequest',
        ...(body !== undefined && { 'Content-Type': 'application/json' })
      },
      cache: 'no-store',
      body: JSON.stringify(body),
      signal: abort.signal
    })
    if (response.status === 401) {
      if (url !== '/login' && url !== '/session' && version === sessionVersion) {
        sessionVersion++
        window.dispatchEvent(new Event('session-expired'))
      }
      throw new Unauthorized('账号或密码不正确')
    }
    if (binary && response.ok && response.headers.get('content-type')?.includes('spreadsheetml')) {
      return await response.blob() as T
    }
    const result: ApiResponse<T> = await response.json()
    if (!response.ok || result.code !== 0) throw new Error(result.msg || '请求失败，请重试')
    if (url === '/login' || url === '/logout') sessionVersion++
    return result.data
  } catch (e) {
    if (abort.signal.aborted) throw new Error('请求超时，请重试')
    if (e instanceof TypeError || e instanceof SyntaxError) throw new Error('无法连接监控服务，请检查网络与后端')
    throw e
  } finally {
    clearTimeout(timer)
  }
}

export const api = {
  session: () => request<Session>('/session'),
  login: (username: string, password: string) => request<Session>('/login', 'POST', { username, password }),
  logout: () => request<void>('/logout', 'POST'),
  audit: () => request<AuditItem[]>('/audit'),
  status: () => request<SystemStatus>('/system/status'),
  devices: () => request<DeviceLatest[]>('/devices/latest'),
  create: (payload: DeviceCreatePayload) => request<DeviceItem>('/devices', 'POST', payload),
  update: (id: string, payload: DeviceUpdatePayload) => request<DeviceItem>(device(id), 'PUT', payload),
  remove: (id: string) => request(device(id), 'DELETE'),
  thresholds: (id: string) => request<Thresholds>(device(id) + '/thresholds'),
  saveLimits: (id: string, limits?: Limits) =>
    request<Thresholds>(device(id) + '/thresholds', limits ? 'PUT' : 'DELETE', limits),
  stats: (deviceId: string) => request<DailyStats>('/stats?' + query({ deviceId })),
  recent: (id: string, limit: number) => request<TelemetryRecord[]>(device(id) + '/recent?' + query({ limit })),
  history: (id: string, start: number, end: number) =>
    request<TelemetryRecord[]>(device(id) + '/history?' + query({ start, end })),
  export: (id: string) => request<Blob>(device(id) + '/export.xlsx', 'GET', undefined, true),
  alerts: (deviceId: string, status: string, limit: number) =>
    request<AlertItem[]>('/alerts?' + query({ deviceId, status, limit })),
  alertStats: (deviceId: string) => request<AlertStats>('/alerts/stats?' + query({ deviceId })),
  act: (id: number, action: 'ack' | 'resolve') => request<AlertItem>(`/alerts/${id}/${action}`, 'POST'),
  anomalies: (deviceId: string, params: Params) =>
    request<PageResult<AnomalyRecord>>('/anomalies?' + query({ deviceId, ...params })),
  anomalyStats: (deviceId: string) => request<AnomalyStats>('/anomalies/stats?' + query({ deviceId })),
  ask: (deviceId: string, question: string) => request<QaResponse>('/qa', 'POST', { deviceId, question })
}
