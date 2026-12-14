<script setup lang="ts">
import type { TelemetryRecord } from '@/api/telemetry'

defineProps<{
  records: TelemetryRecord[]
  loading: boolean
}>()
</script>

<template>
  <section class="panel-card table-card">
    <div class="table-header">
      <div>
        <h2 class="section-title">最近上报记录（最新 20 条）</h2>
        <span class="section-sub">每 5 秒自动轮询刷新 · 温度 ≥ 30℃ 或湿度 ≥ 70% 高亮提示尖峰</span>
      </div>
      <el-tag type="info" effect="plain" size="small" class="tabular-nums">
        展示 {{ records.length }} 条
      </el-tag>
    </div>

    <el-table
      :data="records"
      v-loading="loading && records.length === 0"
      stripe
      size="small"
      style="width: 100%"
      empty-text="暂无上报记录"
    >
      <el-table-column type="index" label="#" width="52" align="center" />
      <el-table-column prop="recordedAt" label="设备采集时间" min-width="170">
        <template #default="{ row }">
          <span class="tabular-nums">{{ row.recordedAt }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="deviceId" label="设备编号" width="120">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ row.deviceId }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="temperature" label="温度 (°C)" width="150">
        <template #default="{ row }">
          <span class="tabular-nums metric-cell" :class="{ 'is-spike-temp': row.temperature >= 30 }">
            {{ Number(row.temperature).toFixed(2) }} °C
          </span>
          <el-tag v-if="row.temperature >= 30" type="danger" size="small" effect="light" class="spike-tag">
            尖峰
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="humidity" label="湿度 (%RH)" width="150">
        <template #default="{ row }">
          <span class="tabular-nums metric-cell" :class="{ 'is-spike-hum': row.humidity >= 70 }">
            {{ Number(row.humidity).toFixed(2) }} %
          </span>
          <el-tag v-if="row.humidity >= 70" type="warning" size="small" effect="light" class="spike-tag">
            偏高
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" label="服务端入库时间" min-width="170">
        <template #default="{ row }">
          <span class="tabular-nums muted-cell">{{ row.createdAt }}</span>
        </template>
      </el-table-column>
    </el-table>
  </section>
</template>

<style scoped>
.table-card {
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.table-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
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
  font-size: 13px;
  color: var(--text-muted);
}

.metric-cell {
  font-weight: 600;
}

.is-spike-temp {
  color: var(--temp-accent);
}

.is-spike-hum {
  color: var(--hum-accent);
}

.spike-tag {
  margin-left: 6px;
}

.muted-cell {
  color: var(--text-secondary);
}
</style>
