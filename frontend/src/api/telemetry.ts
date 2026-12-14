import axios from 'axios'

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
  metric: 'temperature' | 'humidity' | string
  value: number
  threshold: number
  level: AlertLevel | string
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
  id: number
  telemetryId: number | null
  deviceId: string
  metric: 'temperature' | 'humidity' | 'temp_humidity' | string
  method: AnomalyMethod | string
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

const http = axios.create({
  baseURL: '/api',
  timeout: 8000
})

/**
 * 统一解包后端 {"code":0,"msg":"ok","data":...} 结构。
 * 当后端因业务校验失败（如重复 deviceId、设备有历史数据禁止删除）返回 HTTP 400 + ApiResponse JSON 时，
 * 原样提取后端 msg 抛出，确保前端界面可直接向用户展示准确原因。
 */
async function unwrap<T>(promise: Promise<{ data: ApiResponse<T> }>): Promise<T> {
  try {
    const res = await promise
    if (res.data.code !== 0) {
      throw new Error(res.data.msg || `接口返回错误码 ${res.data.code}`)
    }
    return res.data.data
  } catch (err: unknown) {
    if (axios.isAxiosError(err)) {
      const body = err.response?.data as Partial<ApiResponse<unknown>> | undefined
      if (body && typeof body.msg === 'string' && body.msg.trim().length > 0) {
        throw new Error(body.msg)
      }
      throw new Error(err.message || '网络请求失败')
    }
    throw err
  }
}

export function fetchDevices(): Promise<DeviceItem[]> {
  return unwrap(http.get<ApiResponse<DeviceItem[]>>('/devices'))
}

export function createDevice(payload: DeviceCreatePayload): Promise<DeviceItem> {
  return unwrap(http.post<ApiResponse<DeviceItem>>('/devices', payload))
}

export function updateDevice(deviceId: string, payload: DeviceUpdatePayload): Promise<DeviceItem> {
  return unwrap(http.put<ApiResponse<DeviceItem>>(`/devices/${encodeURIComponent(deviceId)}`, payload))
}

export function deleteDevice(deviceId: string): Promise<{ deletedDeviceId: string }> {
  return unwrap(
    http.delete<ApiResponse<{ deletedDeviceId: string }>>(`/devices/${encodeURIComponent(deviceId)}`)
  )
}

export function fetchDevicesLatest(): Promise<DeviceLatest[]> {
  return unwrap(http.get<ApiResponse<DeviceLatest[]>>('/devices/latest'))
}

export function fetchDeviceHistory(
  deviceId: string,
  start?: string,
  end?: string
): Promise<TelemetryRecord[]> {
  return unwrap(
    http.get<ApiResponse<TelemetryRecord[]>>(`/devices/${encodeURIComponent(deviceId)}/history`, {
      params: { start, end }
    })
  )
}

export function fetchDeviceRecent(deviceId: string, limit = 20): Promise<TelemetryRecord[]> {
  return unwrap(
    http.get<ApiResponse<TelemetryRecord[]>>(`/devices/${encodeURIComponent(deviceId)}/recent`, {
      params: { limit }
    })
  )
}

export function fetchTodayStats(deviceId: string): Promise<DailyStats> {
  return unwrap(
    http.get<ApiResponse<DailyStats>>('/stats', {
      params: { deviceId }
    })
  )
}

export function fetchSystemStatus(): Promise<SystemStatus> {
  return unwrap(http.get<ApiResponse<SystemStatus>>('/system/status'))
}

export function fetchAlerts(params?: {
  deviceId?: string
  status?: AlertStatus | ''
  limit?: number
}): Promise<AlertItem[]> {
  return unwrap(
    http.get<ApiResponse<AlertItem[]>>('/alerts', {
      params: {
        deviceId: params?.deviceId || undefined,
        status: params?.status || undefined,
        limit: params?.limit ?? 20
      }
    })
  )
}

export function ackAlert(id: number): Promise<AlertItem> {
  return unwrap(http.post<ApiResponse<AlertItem>>(`/alerts/${id}/ack`))
}

export function resolveAlert(id: number): Promise<AlertItem> {
  return unwrap(http.post<ApiResponse<AlertItem>>(`/alerts/${id}/resolve`))
}

export function fetchAlertStats(deviceId?: string): Promise<AlertStats> {
  return unwrap(
    http.get<ApiResponse<AlertStats>>('/alerts/stats', {
      params: { deviceId: deviceId || undefined }
    })
  )
}

export function fetchAnomalies(params?: {
  deviceId?: string
  method?: AnomalyMethod | ''
  start?: string
  end?: string
  page?: number
  size?: number
}): Promise<PageResult<AnomalyRecord>> {
  return unwrap(
    http.get<ApiResponse<PageResult<AnomalyRecord>>>('/anomalies', {
      params: {
        deviceId: params?.deviceId || undefined,
        method: params?.method || undefined,
        start: params?.start || undefined,
        end: params?.end || undefined,
        page: params?.page ?? 1,
        size: params?.size ?? 10
      }
    })
  )
}

export function fetchAnomalyStats(deviceId?: string): Promise<AnomalyStats> {
  return unwrap(
    http.get<ApiResponse<AnomalyStats>>('/anomalies/stats', {
      params: { deviceId: deviceId || undefined }
    })
  )
}

export function askQa(question: string, deviceId?: string): Promise<QaResponse> {
  return unwrap(
    http.post<ApiResponse<QaResponse>>('/qa', {
      question,
      deviceId: deviceId || undefined
    })
  )
}
