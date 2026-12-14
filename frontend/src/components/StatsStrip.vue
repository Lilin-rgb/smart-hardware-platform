<script setup lang="ts">
import type { DailyStats } from '@/api/telemetry'

defineProps<{
  stats: DailyStats | null
}>()

function fmt(val: number | null | undefined, suffix: string): string {
  return val != null ? `${val.toFixed(2)}${suffix}` : '--'
}
</script>

<template>
  <section class="panel-card stats-bar">
    <div class="stats-meta">
      <span class="stats-title">当日统计概览</span>
      <span class="stats-date tabular-nums">
        {{ stats?.date || '--' }} · 采样 {{ stats?.sampleCount ?? 0 }} 条
      </span>
    </div>

    <div class="stats-items">
      <div class="stat-cell">
        <span class="stat-label">当日最高温</span>
        <span class="stat-val temp-text tabular-nums">{{ fmt(stats?.maxTemperature, ' °C') }}</span>
      </div>
      <div class="stat-cell">
        <span class="stat-label">当日最低温</span>
        <span class="stat-val tabular-nums">{{ fmt(stats?.minTemperature, ' °C') }}</span>
      </div>
      <div class="stat-cell">
        <span class="stat-label">当日平均温</span>
        <span class="stat-val tabular-nums">{{ fmt(stats?.avgTemperature, ' °C') }}</span>
      </div>
      <div class="stat-divider" />
      <div class="stat-cell">
        <span class="stat-label">当日最高湿</span>
        <span class="stat-val hum-text tabular-nums">{{ fmt(stats?.maxHumidity, ' %') }}</span>
      </div>
      <div class="stat-cell">
        <span class="stat-label">当日最低湿</span>
        <span class="stat-val tabular-nums">{{ fmt(stats?.minHumidity, ' %') }}</span>
      </div>
      <div class="stat-cell">
        <span class="stat-label">当日平均湿</span>
        <span class="stat-val tabular-nums">{{ fmt(stats?.avgHumidity, ' %') }}</span>
      </div>
      <div class="stat-divider" />
      <div class="stat-cell">
        <span class="stat-label">当日告警 / 未处理</span>
        <span
          class="stat-val tabular-nums"
          :class="(stats?.unresolvedAlertCount ?? 0) > 0 ? 'alert-text' : ''"
        >
          {{ stats?.todayAlertCount ?? 0 }} / {{ stats?.unresolvedAlertCount ?? 0 }}
        </span>
      </div>
    </div>
  </section>
</template>

<style scoped>
.stats-bar {
  padding: 18px 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  flex-wrap: wrap;
}

.stats-meta {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 150px;
}

.stats-title {
  font-size: 14px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--text-primary);
}

.stats-date {
  font-size: 13px;
  color: var(--text-muted);
}

.stats-items {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.stat-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 96px;
}

.stat-label {
  font-size: 13px;
  color: var(--text-secondary);
}

.stat-val {
  font-size: 17px;
  font-weight: 600;
  letter-spacing: -0.015em;
  color: var(--text-primary);
}

.temp-text {
  color: var(--temp-accent);
}

.hum-text {
  color: var(--hum-accent);
}

.alert-text {
  color: var(--danger-accent);
}

.stat-divider {
  width: 1px;
  height: 32px;
  background: var(--border-color);
}

@media (max-width: 960px) {
  .stat-divider {
    display: none;
  }
}
</style>
