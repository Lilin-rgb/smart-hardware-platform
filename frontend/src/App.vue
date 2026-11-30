<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  fetchDeviceHistory,
  fetchDeviceRecent,
  fetchDevices,
  fetchDevicesLatest,
  fetchSystemStatus,
  fetchTodayStats,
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

const rangePreset = ref<RangePreset>('1h')
const customRange = ref<[string, string] | null>(null)
const loading = ref(false)
const apiError = ref<string | null>(null)

let pollTimer: number | null = null

const currentLatest = computed<DeviceLatest | null>(() => {
  if (!selectedDeviceId.value) return null
  return latestList.value.find((d) => d.deviceId === selectedDeviceId.value) ?? null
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

async function loadDeviceDetail(deviceId: string) {
  if (!deviceId) return
  const { start, end } = resolveTimeWindow()
  const [history, recent, stats] = await Promise.all([
    fetchDeviceHistory(deviceId, start, end),
    fetchDeviceRecent(deviceId, 20),
    fetchTodayStats(deviceId)
  ])
  historyRecords.value = history
  recentRecords.value = recent
  todayStats.value = stats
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

    if (!selectedDeviceId.value && devList.length > 0) {
      selectedDeviceId.value = devList[0].deviceId
    }
    if (selectedDeviceId.value) {
      await loadDeviceDetail(selectedDeviceId.value)
    }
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
      :api-error="apiError"
      :is-dark="isDark"
      @update:selected-device-id="(id) => (selectedDeviceId = id)"
      @toggle-theme="toggleTheme"
    />

    <main class="main-content">
      <el-alert
        v-if="apiError"
        :title="`无法连接后端服务：${apiError}`"
        type="error"
        show-icon
        :closable="false"
      />

      <KpiCards :latest="currentLatest" :loading="loading" @refresh="refreshAll" />

      <StatsStrip :stats="todayStats" />

      <HistoryChart
        :records="historyRecords"
        :range-preset="rangePreset"
        :custom-range="customRange"
        :is-dark="isDark"
        :loading="loading"
        @change-preset="handleChangePreset"
        @change-custom="handleChangeCustom"
        @query-custom="handleQueryCustom"
      />

      <RecentTable :records="recentRecords" :loading="loading" />
    </main>

    <footer class="footer">
      <span>智能硬件数据平台 · 第 1 阶段 MVP（MQTT / HTTP → Spring Boot → MySQL → Vue 3）</span>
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

.footer {
  text-align: center;
  padding: 14px 16px 24px;
  font-size: 12px;
  color: var(--text-muted);
}

@media (max-width: 768px) {
  .main-content {
    padding: 16px 14px 24px;
    gap: 14px;
  }
}
</style>
