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
}

export interface SystemStatus {
  mqttConnected: boolean
  mqttBroker: string
  mqttTopic: string
  redisConnected: boolean
  serverTime: string
}

const http = axios.create({
  baseURL: '/api',
  timeout: 8000
})

// 统一解包后端 {"code":0,"msg":"ok","data":...} 结构
async function unwrap<T>(promise: Promise<{ data: ApiResponse<T> }>): Promise<T> {
  const res = await promise
  if (res.data.code !== 0) {
    throw new Error(res.data.msg || `接口返回错误码 ${res.data.code}`)
  }
  return res.data.data
}

export function fetchDevices(): Promise<DeviceItem[]> {
  return unwrap(http.get<ApiResponse<DeviceItem[]>>('/devices'))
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
