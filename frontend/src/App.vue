<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  fetchAlerts,
  fetchAlertStats,
  fetchAnomalies,
  fetchAnomalyStats,
  fetchDeviceHistory,
  fetchDeviceRecent,
  fetchDevices,
  fetchDevicesLatest,
  fetchSystemStatus,
  fetchTodayStats,
  type AlertItem,
  type AlertStats,
  type AlertStatus,
  type AnomalyMethod,
  type AnomalyRecord,
  type AnomalyStats,
  type DailyStats,
  type DeviceItem,
  type DeviceLatest,
  type SystemStatus,
  type TelemetryRecord
} from '@/api/telemetry'
import TopBar from '@/components/TopBar.vue'
import KpiCards from '@/components/KpiCards.vue'
import StatsStrip from '@/components/StatsStrip.vue'
import HistoryChart, { type RangePreset } from '@/components/HistoryChart.vue'
import AnomalyPanel from '@/components/AnomalyPanel.vue'
import QaPanel from '@/components/QaPanel.vue'
import AlertPanel from '@/components/AlertPanel.vue'
import DeviceManager from '@/components/DeviceManager.vue'
import RecentTable from '@/components/RecentTable.vue'

const POLL_INTERVAL_MS = 5000
const THEME_STORAGE_KEY = 'smart-hardware-theme'

const isDark = ref(false)
const devices = ref<DeviceItem[]>([])
const latestList = ref<DeviceLatest[]>([])
const selectedDeviceId = ref<string>('')
const historyRecords = ref<TelemetryRecord[]>([])
const recentRecords = ref<TelemetryRecord[]>([])
const todayStats = ref<DailyStats | null>(null)
const systemStatus = ref<SystemStatus | null>(null)

const alerts = ref<AlertItem[]>([])
const alertStats = ref<AlertStats | null>(null)
const alertStatusFilter = ref<AlertStatus | ''>('')
const alertScopeDeviceOnly = ref(false)

const chartAnomalies = ref<AnomalyRecord[]>([])
const anomalyRecords = ref<AnomalyRecord[]>([])
const anomalyTotal = ref(0)
const anomalyPage = ref(1)
const anomalyPageSize = 10
const anomalyStats = ref<AnomalyStats | null>(null)
const anomalyMethodFilter = ref<AnomalyMethod | ''>('')
const anomalyScopeDeviceOnly = ref(false)

const rangePreset = ref<RangePreset>('1h')
const customRange = ref<[string, string] | null>(null)
const loading = ref(false)
const apiError = ref<string | null>(null)

let pollTimer: number | null = null

const currentLatest = computed<DeviceLatest | null>(() => {
  if (!selectedDeviceId.value) return null
  return latestList.value.find((d) => d.deviceId === selectedDeviceId.value) ?? null
})

const unresolvedCount = computed(() => alertStats.value?.unresolvedCount ?? 0)

const latestUnresolvedSummary = computed(() => {
  const firstUnresolved = alerts.value.find((a) => a.status !== 'RESOLVED')
  if (!firstUnresolved) return null
  return `${firstUnresolved.deviceId} ${firstUnresolved.message}`
})

function formatLocalDateTime(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return (
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ` +
    `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
  )
}

function resolveTimeWindow(): { start?: string; end?: string } {
  if (rangePreset.value === 'custom') {
    if (customRange.value && customRange.value.length === 2) {
      return { start: customRange.value[0], end: customRange.value[1] }
    }
    return {}
  }
  const now = new Date()
  const hours = rangePreset.value === '1h' ? 1 : rangePreset.value === '6h' ? 6 : 24
  const start = new Date(now.getTime() - hours * 3600 * 1000)
  return {
    start: formatLocalDateTime(start),
    end: formatLocalDateTime(now)
  }
}

async function loadAlerts() {
  const targetDevice = alertScopeDeviceOnly.value ? selectedDeviceId.value : undefined
  const [list, stats] = await Promise.all([
    fetchAlerts({
      deviceId: targetDevice,
      status: alertStatusFilter.value,
      limit: 30
    }),
    fetchAlertStats()
  ])
  alerts.value = list
  alertStats.value = stats
}

async function loadAnomalies() {
  const targetDevice = anomalyScopeDeviceOnly.value ? selectedDeviceId.value : undefined
  const [pageData, stats] = await Promise.all([
    fetchAnomalies({
      deviceId: targetDevice,
      method: anomalyMethodFilter.value,
      page: anomalyPage.value,
      size: anomalyPageSize
    }),
    fetchAnomalyStats(targetDevice)
  ])
  anomalyRecords.value = pageData.records
  anomalyTotal.value = pageData.total
  anomalyStats.value = stats
}

async function loadDeviceDetail(deviceId: string) {
  if (!deviceId) return
  const { start, end } = resolveTimeWindow()
  const [history, recent, stats, windowAnomalies] = await Promise.all([
    fetchDeviceHistory(deviceId, start, end),
    fetchDeviceRecent(deviceId, 20),
    fetchTodayStats(deviceId),
    fetchAnomalies({
      deviceId,
      start,
      end,
      page: 1,
      size: 200
    })
  ])
  historyRecords.value = history
  recentRecords.value = recent
  todayStats.value = stats
  chartAnomalies.value = windowAnomalies.records
}

async function refreshAll() {
  loading.value = true
  try {
    const [devList, latest, status] = await Promise.all([
      fetchDevices(),
      fetchDevicesLatest(),
      fetchSystemStatus()
    ])
    devices.value = devList
    latestList.value = latest
    systemStatus.value = status
    apiError.value = null

    if (
      (!selectedDeviceId.value || !devList.some((d) => d.deviceId === selectedDeviceId.value)) &&
      devList.length > 0
    ) {
      selectedDeviceId.value = devList[0].deviceId
    }

    await Promise.all([
      selectedDeviceId.value ? loadDeviceDetail(selectedDeviceId.value) : Promise.resolve(),
      loadAlerts(),
      loadAnomalies()
    ])
  } catch (err: unknown) {
    apiError.value = err instanceof Error ? err.message : '后端接口连接失败'
  } finally {
    loading.value = false
  }
}

function handleChangePreset(preset: RangePreset) {
  rangePreset.value = preset
  if (preset === 'custom' && !customRange.value) {
    const now = new Date()
    const oneHourAgo = new Date(now.getTime() - 3600 * 1000)
    customRange.value = [formatLocalDateTime(oneHourAgo), formatLocalDateTime(now)]
  }
  if (selectedDeviceId.value) {
    void loadDeviceDetail(selectedDeviceId.value)
  }
}

function handleChangeCustom(range: [string, string] | null) {
  customRange.value = range
}

function handleQueryCustom() {
  if (selectedDeviceId.value) {
    void loadDeviceDetail(selectedDeviceId.value)
  }
}

function handleChangeAlertStatus(status: AlertStatus | '') {
  alertStatusFilter.value = status
  void loadAlerts()
}

function handleChangeAlertScope(deviceOnly: boolean) {
  alertScopeDeviceOnly.value = deviceOnly
  void loadAlerts()
}

function handleChangeAnomalyMethod(method: AnomalyMethod | '') {
  anomalyMethodFilter.value = method
  anomalyPage.value = 1
  void loadAnomalies()
}

function handleChangeAnomalyScope(deviceOnly: boolean) {
  anomalyScopeDeviceOnly.value = deviceOnly
  anomalyPage.value = 1
  void loadAnomalies()
}

function handleChangeAnomalyPage(page: number) {
  anomalyPage.value = page
  void loadAnomalies()
}

function jumpToAlerts() {
  const el = document.getElementById('alerts-section')
  if (el) {
    el.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }
}

function applyTheme(dark: boolean) {
  isDark.value = dark
  document.documentElement.classList.toggle('dark', dark)
  localStorage.setItem(THEME_STORAGE_KEY, dark ? 'dark' : 'light')
}

function toggleTheme() {
  applyTheme(!isDark.value)
}

watch(selectedDeviceId, (newId, oldId) => {
  if (newId && newId !== oldId) {
    void loadDeviceDetail(newId)
    if (alertScopeDeviceOnly.value) {
      void loadAlerts()
    }
    if (anomalyScopeDeviceOnly.value) {
      anomalyPage.value = 1
      void loadAnomalies()
    }
  }
})

onMounted(() => {
  const saved = localStorage.getItem(THEME_STORAGE_KEY)
  if (saved === 'dark') {
    applyTheme(true)
  } else if (saved === 'light') {
    applyTheme(false)
  } else {
    applyTheme(window.matchMedia('(prefers-color-scheme: dark)').matches)
  }

  void refreshAll()
  pollTimer = window.setInterval(() => {
    void refreshAll()
  }, POLL_INTERVAL_MS)
})

onBeforeUnmount(() => {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
})
</script>

<template>
  <div class="dashboard-shell">
    <TopBar
      :devices="devices"
      :selected-device-id="selectedDeviceId"
      :system-status="systemStatus"
      :unresolved-alert-count="unresolvedCount"
      :api-error="apiError"
      :is-dark="isDark"
      @update:selected-device-id="(id) => (selectedDeviceId = id)"
      @toggle-theme="toggleTheme"
      @jump-alerts="jumpToAlerts"
    />

    <main class="main-content">
      <el-alert
        v-if="apiError"
        :title="`无法连接后端服务：${apiError}`"
        type="error"
        show-icon
        :closable="false"
      />

      <!-- 顶部未处理告警横条：仅存在 TRIGGERED / ACKED 告警时醒目展示 -->
      <section v-if="unresolvedCount > 0" class="alert-banner" role="alert">
        <div class="alert-banner-left">
          <span class="alert-banner-icon" aria-hidden="true">
            <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2.2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M12 9v4m0 4h.01M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z" />
            </svg>
          </span>
          <div class="alert-banner-copy">
            <strong class="tabular-nums">
              当前有 {{ unresolvedCount }} 条未处理告警（待确认 {{ alertStats?.triggeredCount ?? 0 }}，已确认 {{ alertStats?.ackedCount ?? 0 }}）
            </strong>
            <span v-if="latestUnresolvedSummary" class="alert-banner-detail">
              {{ latestUnresolvedSummary }}
            </span>
          </div>
        </div>
        <button type="button" class="alert-banner-btn" @click="jumpToAlerts">
          立即处理
        </button>
      </section>

      <KpiCards :latest="currentLatest" :loading="loading" @refresh="refreshAll" />

      <StatsStrip :stats="todayStats" />

      <HistoryChart
        :records="historyRecords"
        :anomalies="chartAnomalies"
        :range-preset="rangePreset"
        :custom-range="customRange"
        :is-dark="isDark"
        :loading="loading"
        @change-preset="handleChangePreset"
        @change-custom="handleChangeCustom"
        @query-custom="handleQueryCustom"
      />

      <QaPanel :selected-device-id="selectedDeviceId" />

      <AnomalyPanel
        :records="anomalyRecords"
        :total="anomalyTotal"
        :page="anomalyPage"
        :page-size="anomalyPageSize"
        :stats="anomalyStats"
        :method-filter="anomalyMethodFilter"
        :scope-device-only="anomalyScopeDeviceOnly"
        :selected-device-id="selectedDeviceId"
        :loading="loading"
        @change-method="handleChangeAnomalyMethod"
        @change-scope="handleChangeAnomalyScope"
        @change-page="handleChangeAnomalyPage"
      />

      <AlertPanel
        :alerts="alerts"
        :alert-stats="alertStats"
        :status-filter="alertStatusFilter"
        :scope-device-only="alertScopeDeviceOnly"
        :selected-device-id="selectedDeviceId"
        :loading="loading"
        @change-status="handleChangeAlertStatus"
        @change-scope="handleChangeAlertScope"
        @mutated="refreshAll"
      />

      <DeviceManager
        :devices="devices"
        :selected-device-id="selectedDeviceId"
        :loading="loading"
        @select-device="(id) => (selectedDeviceId = id)"
        @mutated="refreshAll"
      />

      <RecentTable :records="recentRecords" :loading="loading" />
    </main>

    <footer class="footer">
      <span>智能硬件数据平台 · 第 3 阶段（固定 3σ &amp; 孤立森林异常检测 · 受限模板问答 · 阈值告警 · Redis 热点缓存 · 设备管理）</span>
    </footer>
  </div>
</template>

<style scoped>
.dashboard-shell {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
}

.main-content {
  flex: 1;
  width: 100%;
  max-width: 1360px;
  margin: 0 auto;
  padding: 22px 24px 32px;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.alert-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
  padding: 14px 20px;
  border-radius: var(--radius-lg);
  background: var(--danger-glass);
  backdrop-filter: var(--glass-blur);
  -webkit-backdrop-filter: var(--glass-blur);
  border: 1px solid var(--danger-border);
  box-shadow: var(--shadow-card);
  color: var(--danger-accent);
  transition: background-color 0.22s var(--ease-apple),
    border-color 0.22s var(--ease-apple),
    box-shadow 0.22s var(--ease-apple);
}

.alert-banner-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  flex: 1;
}

.alert-banner-icon {
  width: 34px;
  height: 34px;
  border-radius: var(--radius-md);
  background: var(--danger-soft);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.alert-banner-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 13px;
  min-width: 0;
}

.alert-banner-detail {
  color: var(--text-primary);
  opacity: 0.84;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.alert-banner-btn {
  border: 1px solid var(--danger-accent);
  background: var(--danger-accent);
  color: #ffffff;
  font-size: 13px;
  font-weight: 600;
  padding: 8px 16px;
  border-radius: var(--radius-md);
  cursor: pointer;
  flex-shrink: 0;
  transition: opacity 0.18s var(--ease-apple),
    transform 0.18s var(--ease-apple);
}

.alert-banner-btn:hover {
  opacity: 0.9;
  transform: translateY(-1px);
}

.footer {
  text-align: center;
  padding: 14px 16px 24px;
  font-size: 13px;
  color: var(--text-muted);
}

@media (max-width: 768px) {
  .main-content {
    padding: 16px 14px 24px;
    gap: 14px;
  }
  .alert-banner-detail {
    white-space: normal;
  }
}
</style>
