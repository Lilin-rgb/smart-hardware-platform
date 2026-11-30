<script setup lang="ts">
import { computed } from 'vue'
import type { DeviceLatest } from '@/api/telemetry'

const props = defineProps<{
  latest: DeviceLatest | null
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
}>()

interface TrendInfo {
  direction: 'up' | 'down' | 'flat' | 'none'
  symbol: string
  deltaText: string
}

function calcTrend(curr: number | null | undefined, prev: number | null | undefined, unit: string): TrendInfo {
  if (curr == null || prev == null) {
    return { direction: 'none', symbol: '—', deltaText: '暂无对比' }
  }
  const diff = Number((curr - prev).toFixed(2))
  if (diff > 0) {
    return { direction: 'up', symbol: '↑', deltaText: `+${diff.toFixed(2)}${unit}` }
  }
  if (diff < 0) {
    return { direction: 'down', symbol: '↓', deltaText: `${diff.toFixed(2)}${unit}` }
  }
  return { direction: 'flat', symbol: '→', deltaText: `0.00${unit}` }
}

const tempTrend = computed(() =>
  calcTrend(props.latest?.temperature, props.latest?.prevTemperature, '℃')
)

const humTrend = computed(() =>
  calcTrend(props.latest?.humidity, props.latest?.prevHumidity, '%')
)

const tempComfort = computed(() => {
  const t = props.latest?.temperature
  if (t == null) return { text: '等待上报', type: 'info' as const }
  if (t >= 30) return { text: '偏高 / 尖峰', type: 'danger' as const }
  if (t < 18) return { text: '偏低', type: 'warning' as const }
  return { text: '舒适区间', type: 'success' as const }
})

const humComfort = computed(() => {
  const h = props.latest?.humidity
  if (h == null) return { text: '等待上报', type: 'info' as const }
  if (h >= 70) return { text: '偏湿 / 尖峰', type: 'warning' as const }
  if (h < 35) return { text: '偏干', type: 'warning' as const }
  return { text: '湿度适宜', type: 'success' as const }
})

const isOnline = computed(() => props.latest?.status === 'online')
</script>

<template>
  <section class="kpi-grid">
    <!-- 实时温度卡片 -->
    <article class="panel-card kpi-card temp-card">
      <div class="kpi-head">
        <div class="kpi-title-wrap">
          <div class="kpi-icon temp-icon" aria-hidden="true">
            <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M14 14.76V3.5a2.5 2.5 0 0 0-5 0v11.26a4.5 4.5 0 1 0 5 0z" />
            </svg>
          </div>
          <span class="kpi-label">实时温度</span>
        </div>
        <el-tag :type="tempComfort.type" size="small" effect="light" round>
          {{ tempComfort.text }}
        </el-tag>
      </div>

      <div class="kpi-body">
        <div class="kpi-value-row">
          <span class="kpi-value tabular-nums">
            {{ latest?.temperature != null ? latest.temperature.toFixed(2) : '--' }}
          </span>
          <span class="kpi-unit">°C</span>
        </div>
        <div class="trend-badge" :class="`trend-${tempTrend.direction}`">
          <span class="trend-arrow">{{ tempTrend.symbol }}</span>
          <span class="tabular-nums">{{ tempTrend.deltaText }}</span>
          <span class="trend-hint">较上一条</span>
        </div>
      </div>

      <div class="kpi-foot">
        <span class="foot-label">采集时间</span>
        <span class="foot-val tabular-nums">{{ latest?.recordedAt || '暂无数据' }}</span>
      </div>
    </article>

    <!-- 实时湿度卡片 -->
    <article class="panel-card kpi-card hum-card">
      <div class="kpi-head">
        <div class="kpi-title-wrap">
          <div class="kpi-icon hum-icon" aria-hidden="true">
            <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M12 2.69l5.66 5.66a8 8 0 1 1-11.31 0z" />
            </svg>
          </div>
          <span class="kpi-label">实时湿度</span>
        </div>
        <el-tag :type="humComfort.type" size="small" effect="light" round>
          {{ humComfort.text }}
        </el-tag>
      </div>

      <div class="kpi-body">
        <div class="kpi-value-row">
          <span class="kpi-value tabular-nums">
            {{ latest?.humidity != null ? latest.humidity.toFixed(2) : '--' }}
          </span>
          <span class="kpi-unit">%RH</span>
        </div>
        <div class="trend-badge" :class="`trend-${humTrend.direction}`">
          <span class="trend-arrow">{{ humTrend.symbol }}</span>
          <span class="tabular-nums">{{ humTrend.deltaText }}</span>
          <span class="trend-hint">较上一条</span>
        </div>
      </div>

      <div class="kpi-foot">
        <span class="foot-label">采集时间</span>
        <span class="foot-val tabular-nums">{{ latest?.recordedAt || '暂无数据' }}</span>
      </div>
    </article>

    <!-- 设备在线状态卡片 -->
    <article class="panel-card kpi-card status-card">
      <div class="kpi-head">
        <div class="kpi-title-wrap">
          <div class="kpi-icon status-icon" :class="isOnline ? 'is-online' : 'is-offline'" aria-hidden="true">
            <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2">
              <rect x="4" y="4" width="16" height="16" rx="3" />
              <path d="M9 9h6v6H9z" />
            </svg>
          </div>
          <span class="kpi-label">设备状态</span>
        </div>
        <el-button size="small" plain :loading="loading" @click="emit('refresh')">
          刷新数据
        </el-button>
      </div>

      <div class="status-main">
        <div class="status-badge-lg" :class="isOnline ? 'is-online' : 'is-offline'">
          <span class="pulse-dot" :class="isOnline ? 'online' : 'offline'" />
          <span>{{ isOnline ? '在线 Online' : '离线 Offline' }}</span>
        </div>
        <div class="device-meta">
          <div class="meta-line">
            <span class="meta-key">设备</span>
            <span class="meta-val">{{ latest?.name || latest?.deviceId || '--' }} ({{ latest?.deviceId || '--' }})</span>
          </div>
          <div class="meta-line">
            <span class="meta-key">位置</span>
            <span class="meta-val">{{ latest?.location || '未配置位置' }}</span>
          </div>
        </div>
      </div>

      <div class="kpi-foot">
        <span class="foot-label">上次上报（&gt;90s 离线）</span>
        <span class="foot-val tabular-nums">{{ latest?.lastSeen || '尚未收到上报' }}</span>
      </div>
    </article>
  </section>
</template>

<style scoped>
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 18px;
}

.kpi-card {
  padding: 20px 22px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 16px;
  position: relative;
  overflow: hidden;
}

.temp-card::before,
.hum-card::before,
.status-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 3px;
}

.temp-card::before {
  background: linear-gradient(90deg, #f97316, #fb923c);
}

.hum-card::before {
  background: linear-gradient(90deg, #0ea5e9, #38bdf8);
}

.status-card::before {
  background: linear-gradient(90deg, #10b981, #2563eb);
}

.kpi-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.kpi-title-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
}

.kpi-icon {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.temp-icon {
  background: var(--temp-soft);
  color: var(--temp-accent);
}

.hum-icon {
  background: var(--hum-soft);
  color: var(--hum-accent);
}

.status-icon.is-online {
  background: var(--online-soft);
  color: var(--online-accent);
}

.status-icon.is-offline {
  background: var(--offline-soft);
  color: var(--offline-accent);
}

.kpi-label {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-secondary);
}

.kpi-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.kpi-value-row {
  display: flex;
  align-items: baseline;
  gap: 6px;
}

.kpi-value {
  font-size: 40px;
  font-weight: 700;
  letter-spacing: -0.03em;
  line-height: 1.05;
  color: var(--text-primary);
}

.kpi-unit {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-secondary);
}

.trend-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  align-self: flex-start;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
}

.trend-up {
  background: var(--temp-soft);
  color: var(--temp-accent);
}

.trend-down {
  background: var(--hum-soft);
  color: var(--hum-accent);
}

.trend-flat,
.trend-none {
  background: var(--bg-card-subtle);
  color: var(--text-secondary);
}

.trend-arrow {
  font-size: 13px;
  font-weight: 700;
}

.trend-hint {
  font-weight: 400;
  opacity: 0.8;
}

.status-main {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.status-badge-lg {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  align-self: flex-start;
  padding: 6px 14px;
  border-radius: 999px;
  font-size: 15px;
  font-weight: 700;
}

.status-badge-lg.is-online {
  background: var(--online-soft);
  color: var(--online-accent);
}

.status-badge-lg.is-offline {
  background: var(--offline-soft);
  color: var(--offline-accent);
}

.device-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.meta-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.meta-key {
  color: var(--text-muted);
  min-width: 34px;
}

.meta-val {
  color: var(--text-primary);
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.kpi-foot {
  padding-top: 12px;
  border-top: 1px solid var(--border-subtle);
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  gap: 8px;
}

.foot-label {
  color: var(--text-muted);
}

.foot-val {
  color: var(--text-secondary);
  font-weight: 500;
}

@media (max-width: 1024px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .status-card {
    grid-column: span 2;
  }
}

@media (max-width: 640px) {
  .kpi-grid {
    grid-template-columns: 1fr;
  }
  .status-card {
    grid-column: span 1;
  }
  .kpi-value {
    font-size: 34px;
  }
}
</style>
