<script setup lang="ts">
import type { DeviceItem, SystemStatus } from '@/api/telemetry'

defineProps<{
  devices: DeviceItem[]
  selectedDeviceId: string
  systemStatus: SystemStatus | null
  unresolvedAlertCount: number
  apiError: string | null
  isDark: boolean
}>()

const emit = defineEmits<{
  (e: 'update:selectedDeviceId', value: string): void
  (e: 'toggle-theme'): void
  (e: 'jump-alerts'): void
}>()
</script>

<template>
  <header class="topbar">
    <div class="topbar-inner">
      <!-- 左侧：品牌标识与标题 -->
      <div class="brand">
        <div class="brand-icon" aria-hidden="true">
          <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2">
            <path stroke-linecap="round" stroke-linejoin="round" d="M3 13h3l2.5-6 4 11 2.5-5H21" />
          </svg>
        </div>
        <div class="brand-text">
          <h1 class="brand-title">智能硬件数据平台</h1>
          <span class="brand-sub">DHT11 温湿度实时监控看板</span>
        </div>
      </div>

      <!-- 右侧：未处理告警角标 + 设备选择器 + MQTT 状态灯 + 深浅色切换 -->
      <div class="controls">
        <button
          v-if="unresolvedAlertCount > 0"
          type="button"
          class="alert-pill"
          title="查看未处理告警"
          @click="emit('jump-alerts')"
        >
          <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2.2">
            <path stroke-linecap="round" stroke-linejoin="round" d="M12 9v4m0 4h.01M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z" />
          </svg>
          <span class="tabular-nums">{{ unresolvedAlertCount }} 条未处理告警</span>
        </button>

        <el-select
          :model-value="selectedDeviceId"
          placeholder="选择监控设备"
          class="device-select"
          @update:model-value="(val: string) => emit('update:selectedDeviceId', val)"
        >
          <el-option
            v-for="dev in devices"
            :key="dev.deviceId"
            :label="`${dev.name || dev.deviceId} (${dev.deviceId})`"
            :value="dev.deviceId"
          >
            <div class="device-option">
              <span class="pulse-dot" :class="dev.status === 'online' ? 'online' : 'offline'" />
              <span class="device-option-name">{{ dev.name || dev.deviceId }}</span>
              <span class="device-option-id">{{ dev.deviceId }}</span>
            </div>
          </el-option>
        </el-select>

        <!-- MQTT 连接状态灯 + 诊断浮层 -->
        <el-popover placement="bottom-end" :width="280" trigger="hover">
          <template #reference>
            <button
              type="button"
              class="mqtt-pill"
              :class="systemStatus?.mqttConnected && !apiError ? 'is-ok' : 'is-err'"
            >
              <span
                class="pulse-dot"
                :class="systemStatus?.mqttConnected && !apiError ? 'online' : 'offline'"
              />
              <span>MQTT {{ systemStatus?.mqttConnected && !apiError ? '已连接' : '未连接' }}</span>
            </button>
          </template>
          <div class="diag-box">
            <div class="diag-title">连接诊断信息</div>
            <div class="diag-row">
              <span class="diag-label">MQTT 状态</span>
              <el-tag :type="systemStatus?.mqttConnected ? 'success' : 'danger'" size="small">
                {{ systemStatus?.mqttConnected ? 'Connected' : 'Disconnected' }}
              </el-tag>
            </div>
            <div class="diag-row">
              <span class="diag-label">Broker</span>
              <span class="diag-val">{{ systemStatus?.mqttBroker || '--' }}</span>
            </div>
            <div class="diag-row">
              <span class="diag-label">订阅主题</span>
              <span class="diag-val">{{ systemStatus?.mqttTopic || 'device/+/telemetry' }}</span>
            </div>
            <div class="diag-row">
              <span class="diag-label">Redis 连通</span>
              <el-tag :type="systemStatus?.redisConnected ? 'success' : 'warning'" size="small">
                {{ systemStatus?.redisConnected ? 'PONG' : 'Offline' }}
              </el-tag>
            </div>
            <div class="diag-row">
              <span class="diag-label">服务端时间</span>
              <span class="diag-val tabular-nums">{{ systemStatus?.serverTime || '--' }}</span>
            </div>
          </div>
        </el-popover>

        <!-- 浅色 / 深色模式切换 -->
        <button
          type="button"
          class="theme-btn"
          :title="isDark ? '切换为浅色模式' : '切换为深色模式'"
          @click="emit('toggle-theme')"
        >
          <svg
            v-if="isDark"
            viewBox="0 0 24 24"
            width="18"
            height="18"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
          >
            <circle cx="12" cy="12" r="4" />
            <path
              stroke-linecap="round"
              d="M12 2v2m0 16v2M4.93 4.93l1.41 1.41m11.32 11.32l1.41 1.41M2 12h2m16 0h2M4.93 19.07l1.41-1.41m11.32-11.32l1.41-1.41"
            />
          </svg>
          <svg
            v-else
            viewBox="0 0 24 24"
            width="18"
            height="18"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
          >
            <path
              stroke-linecap="round"
              stroke-linejoin="round"
              d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"
            />
          </svg>
          <span class="theme-label">{{ isDark ? '浅色' : '深色' }}</span>
        </button>
      </div>
    </div>
  </header>
</template>

<style scoped>
.topbar {
  position: sticky;
  top: 0;
  z-index: 30;
  backdrop-filter: blur(20px) saturate(180%);
  -webkit-backdrop-filter: blur(20px) saturate(180%);
  background: var(--bg-header);
  border-bottom: 1px solid var(--border-color);
  transition: background-color 0.22s var(--ease-apple),
    border-color 0.22s var(--ease-apple);
}

.topbar-inner {
  max-width: 1360px;
  margin: 0 auto;
  padding: 12px 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
}

.brand-icon {
  width: 40px;
  height: 40px;
  border-radius: var(--radius-md);
  background: #0071e3;
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 4px 14px rgba(0, 113, 227, 0.26);
  flex-shrink: 0;
}

.brand-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.brand-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--text-primary);
  line-height: 1.25;
}

.brand-sub {
  font-size: 13px;
  color: var(--text-secondary);
}

.controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.device-select {
  width: 240px;
}

.device-option {
  display: flex;
  align-items: center;
  gap: 8px;
}

.device-option-name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
}

.device-option-id {
  font-size: 12px;
  color: var(--text-muted);
}

.alert-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 13px;
  border-radius: 999px;
  border: 1px solid var(--danger-border);
  background: var(--danger-soft);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  color: var(--danger-accent);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.18s var(--ease-apple),
    border-color 0.18s var(--ease-apple),
    transform 0.18s var(--ease-apple);
}

.alert-pill:hover {
  border-color: var(--danger-accent);
  transform: translateY(-1px);
}

.mqtt-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 34px;
  padding: 0 13px;
  border-radius: 999px;
  border: 1px solid var(--border-control);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  background: var(--bg-control);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  color: var(--text-primary);
  transition: border-color 0.2s var(--ease-apple),
    background-color 0.2s var(--ease-apple),
    color 0.2s var(--ease-apple);
}

.mqtt-pill.is-ok {
  border-color: var(--online-border);
  background: var(--online-soft);
  color: var(--online-accent);
}

.mqtt-pill.is-err {
  border-color: var(--danger-border);
  background: var(--offline-soft);
  color: var(--offline-accent);
}

.theme-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 13px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-control);
  background: var(--bg-control);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  color: var(--text-primary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 0.2s var(--ease-apple),
    color 0.2s var(--ease-apple),
    background-color 0.2s var(--ease-apple);
}

.theme-btn:hover {
  background: var(--bg-control-hover);
  border-color: var(--brand-primary);
  color: var(--brand-primary);
}

.diag-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.diag-title {
  font-size: 14px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--text-primary);
  padding-bottom: 8px;
  border-bottom: 1px solid var(--border-subtle);
}

.diag-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  gap: 8px;
}

.diag-label {
  color: var(--text-secondary);
}

.diag-val {
  color: var(--text-primary);
  font-weight: 500;
}

@media (max-width: 768px) {
  .topbar-inner {
    padding: 12px 16px;
  }
  .device-select {
    width: 190px;
  }
  .theme-label {
    display: none;
  }
}
</style>
