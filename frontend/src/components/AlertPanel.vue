<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  ackAlert,
  resolveAlert,
  type AlertItem,
  type AlertStats,
  type AlertStatus
} from '@/api/telemetry'

const props = defineProps<{
  alerts: AlertItem[]
  alertStats: AlertStats | null
  statusFilter: AlertStatus | ''
  scopeDeviceOnly: boolean
  selectedDeviceId: string
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'change-status', value: AlertStatus | ''): void
  (e: 'change-scope', deviceOnly: boolean): void
  (e: 'mutated'): void
}>()

const busyId = ref<number | null>(null)

const statusOptions: { value: AlertStatus | ''; label: string }[] = [
  { value: '', label: '全部' },
  { value: 'TRIGGERED', label: '待确认' },
  { value: 'ACKED', label: '已确认' },
  { value: 'RESOLVED', label: '已解决' }
]

function metricLabel(metric: string): string {
  if (metric === 'temperature') return '温度'
  if (metric === 'humidity') return '湿度'
  return metric
}

function metricUnit(metric: string): string {
  if (metric === 'temperature') return '°C'
  if (metric === 'humidity') return '%'
  return ''
}

function statusTagType(status: AlertStatus): 'danger' | 'warning' | 'success' {
  if (status === 'TRIGGERED') return 'danger'
  if (status === 'ACKED') return 'warning'
  return 'success'
}

function statusText(status: AlertStatus): string {
  if (status === 'TRIGGERED') return '待确认'
  if (status === 'ACKED') return '已确认'
  return '已解决'
}

async function handleAck(row: AlertItem) {
  busyId.value = row.id
  try {
    await ackAlert(row.id)
    ElMessage.success(`告警 #${row.id} 已确认`)
    emit('mutated')
  } catch (err: unknown) {
    ElMessage.error(err instanceof Error ? err.message : '确认告警失败')
  } finally {
    busyId.value = null
  }
}

async function handleResolve(row: AlertItem) {
  busyId.value = row.id
  try {
    await resolveAlert(row.id)
    ElMessage.success(`告警 #${row.id} 已标记为解决`)
    emit('mutated')
  } catch (err: unknown) {
    ElMessage.error(err instanceof Error ? err.message : '解决告警失败')
  } finally {
    busyId.value = null
  }
}
</script>

<template>
  <section id="alerts-section" class="panel-card alert-card">
    <div class="section-header">
      <div>
        <h2 class="section-title">阈值告警中心</h2>
        <p class="section-sub tabular-nums">
          今日告警 {{ alertStats?.todayCount ?? 0 }} 条，未处理 {{ alertStats?.unresolvedCount ?? 0 }} 条（连续 3 次超限触发，10 分钟防抖冷却）
        </p>
      </div>

      <div class="header-controls">
        <label class="scope-switch">
          <el-switch
            :model-value="props.scopeDeviceOnly"
            size="small"
            @update:model-value="(val: string | number | boolean) => emit('change-scope', Boolean(val))"
          />
          <span>仅看 {{ props.selectedDeviceId || '当前设备' }}</span>
        </label>

        <div class="segmented" role="tablist" aria-label="告警状态筛选">
          <button
            v-for="opt in statusOptions"
            :key="opt.label"
            type="button"
            role="tab"
            :aria-selected="props.statusFilter === opt.value"
            class="seg-btn"
            :class="{ active: props.statusFilter === opt.value }"
            @click="emit('change-status', opt.value)"
          >
            {{ opt.label }}
          </button>
        </div>
      </div>
    </div>

    <el-table
      :data="props.alerts"
      v-loading="props.loading && props.alerts.length === 0"
      stripe
      size="small"
      style="width: 100%"
      empty-text="当前筛选条件下暂无告警记录"
    >
      <el-table-column prop="deviceId" label="设备" width="120">
        <template #default="{ row }">
          <span class="device-code">{{ row.deviceId }}</span>
        </template>
      </el-table-column>

      <el-table-column prop="metric" label="指标" width="84">
        <template #default="{ row }">
          <span>{{ metricLabel(row.metric) }}</span>
        </template>
      </el-table-column>

      <el-table-column label="实测值 / 阈值" width="168">
        <template #default="{ row }">
          <span class="tabular-nums value-strong" :class="row.level === 'critical' ? 'text-danger' : 'text-warning'">
            {{ Number(row.value).toFixed(2) }}{{ metricUnit(row.metric) }}
          </span>
          <span class="tabular-nums threshold-sub">
            / {{ Number(row.threshold).toFixed(2) }}{{ metricUnit(row.metric) }}
          </span>
        </template>
      </el-table-column>

      <el-table-column prop="level" label="级别" width="96">
        <template #default="{ row }">
          <el-tag
            :type="row.level === 'critical' ? 'danger' : 'warning'"
            size="small"
            effect="light"
          >
            {{ row.level === 'critical' ? '严重' : '警告' }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column prop="triggeredAt" label="触发时间" width="168">
        <template #default="{ row }">
          <span class="tabular-nums">{{ row.triggeredAt }}</span>
        </template>
      </el-table-column>

      <el-table-column prop="status" label="状态" width="92">
        <template #default="{ row }">
          <el-tag :type="statusTagType(row.status)" size="small" effect="plain">
            {{ statusText(row.status) }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column prop="message" label="说明" min-width="210" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="muted-text">{{ row.message || '--' }}</span>
        </template>
      </el-table-column>

      <el-table-column label="处理操作" width="152" fixed="right">
        <template #default="{ row }">
          <div class="action-group">
            <el-button
              v-if="row.status === 'TRIGGERED'"
              type="warning"
              link
              size="small"
              :loading="busyId === row.id"
              @click="handleAck(row)"
            >
              确认
            </el-button>
            <el-button
              v-if="row.status !== 'RESOLVED'"
              type="success"
              link
              size="small"
              :loading="busyId === row.id"
              @click="handleResolve(row)"
            >
              解决
            </el-button>
            <span v-if="row.status === 'RESOLVED'" class="resolved-hint tabular-nums">
              已完结
            </span>
          </div>
        </template>
      </el-table-column>
    </el-table>
  </section>
</template>

<style scoped>
.alert-card {
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  scroll-margin-top: 78px;
}

.section-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}

.section-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  letter-spacing: -0.015em;
  color: var(--text-primary);
}

.section-sub {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--text-muted);
}

.header-controls {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.scope-switch {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--text-secondary);
  cursor: pointer;
}

.segmented {
  display: inline-flex;
  padding: 3px;
  border-radius: var(--radius-md);
  background: var(--bg-card-subtle);
  border: 1px solid var(--border-subtle);
}

.seg-btn {
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  padding: 5px 12px;
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: background-color 0.18s var(--ease-apple),
    color 0.18s var(--ease-apple),
    box-shadow 0.18s var(--ease-apple);
}

.seg-btn:hover {
  color: var(--text-primary);
}

.seg-btn.active {
  background: var(--bg-segmented-active);
  color: var(--text-segmented-active);
  font-weight: 600;
  box-shadow: var(--shadow-segmented);
}

.device-code {
  font-weight: 600;
  color: var(--text-primary);
}

.value-strong {
  font-weight: 600;
}

.text-warning {
  color: var(--warning-accent);
}

.text-danger {
  color: var(--danger-accent);
}

.threshold-sub {
  font-size: 12px;
  color: var(--text-muted);
  margin-left: 2px;
}

.muted-text {
  color: var(--text-secondary);
}

.action-group {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.resolved-hint {
  font-size: 12px;
  color: var(--text-muted);
}
</style>
