<script setup lang="ts">
import type { AnomalyMethod, AnomalyRecord, AnomalyStats } from '@/api/telemetry'

const props = defineProps<{
  records: AnomalyRecord[]
  total: number
  page: number
  pageSize: number
  stats: AnomalyStats | null
  methodFilter: AnomalyMethod | ''
  scopeDeviceOnly: boolean
  selectedDeviceId: string
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'change-method', value: AnomalyMethod | ''): void
  (e: 'change-scope', deviceOnly: boolean): void
  (e: 'change-page', page: number): void
}>()

const methodOptions: { value: AnomalyMethod | ''; label: string }[] = [
  { value: '', label: '全部' },
  { value: 'THREE_SIGMA', label: '固定 3σ' },
  { value: 'ISOLATION_FOREST', label: '孤立森林' },
  { value: 'BOTH', label: '双法命中' }
]

function methodLabel(method: string): string {
  if (method === 'BOTH') return '3σ + 孤立森林'
  if (method === 'ISOLATION_FOREST') return '孤立森林'
  return '固定 3σ'
}

function methodTagType(method: string): 'danger' | 'warning' | 'primary' {
  if (method === 'BOTH') return 'danger'
  if (method === 'ISOLATION_FOREST') return 'primary'
  return 'warning'
}

function metricLabel(metric: string): string {
  if (metric === 'temperature') return '温度'
  if (metric === 'humidity') return '湿度'
  return '温湿度二维'
}
</script>

<template>
  <section id="anomalies-section" class="panel-card anomaly-card">
    <div class="section-header">
      <div>
        <h2 class="section-title">统计异常检测</h2>
        <p class="section-sub tabular-nums">
          今日异常 {{ props.stats?.todayCount ?? 0 }} 条，累计 {{ props.stats?.totalCount ?? 0 }} 条
          （固定 3σ 主方法 + 二维孤立森林，窗口 N={{ props.stats?.windowSize ?? 100 }}，最小样本 {{ props.stats?.minSamples ?? 20 }}）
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

        <div class="segmented" role="tablist" aria-label="异常检出方法筛选">
          <button
            v-for="opt in methodOptions"
            :key="opt.label"
            type="button"
            role="tab"
            :aria-selected="props.methodFilter === opt.value"
            class="seg-btn"
            :class="{ active: props.methodFilter === opt.value }"
            @click="emit('change-method', opt.value)"
          >
            {{ opt.label }}
          </button>
        </div>
      </div>
    </div>

    <div class="method-summary">
      <div class="summary-chip">
        <span class="chip-label">仅固定 3σ</span>
        <strong class="chip-value tabular-nums">{{ props.stats?.threeSigmaCount ?? 0 }}</strong>
      </div>
      <div class="summary-chip">
        <span class="chip-label">仅孤立森林</span>
        <strong class="chip-value chip-blue tabular-nums">{{ props.stats?.isolationForestCount ?? 0 }}</strong>
      </div>
      <div class="summary-chip">
        <span class="chip-label">双法共同命中</span>
        <strong class="chip-value chip-danger tabular-nums">{{ props.stats?.bothCount ?? 0 }}</strong>
      </div>
      <div class="summary-chip chip-wide">
        <span class="chip-label">最近异常时间</span>
        <strong class="chip-value tabular-nums">{{ props.stats?.latestAnomalyAt || '暂无记录' }}</strong>
      </div>
    </div>

    <el-table
      :data="props.records"
      v-loading="props.loading && props.records.length === 0"
      stripe
      size="small"
      style="width: 100%"
      empty-text="当前筛选条件下暂无异常检测记录（样本数达到最小窗口且偏离统计基线时自动记录）"
    >
      <el-table-column prop="recordedAt" label="采集时间" width="166">
        <template #default="{ row }">
          <span class="tabular-nums">{{ row.recordedAt }}</span>
        </template>
      </el-table-column>

      <el-table-column prop="deviceId" label="设备" width="116">
        <template #default="{ row }">
          <span class="device-code">{{ row.deviceId }}</span>
        </template>
      </el-table-column>

      <el-table-column label="温湿度" width="152">
        <template #default="{ row }">
          <span class="tabular-nums temp-val">{{ Number(row.temperature).toFixed(2) }}°C</span>
          <span class="sep">/</span>
          <span class="tabular-nums hum-val">{{ Number(row.humidity).toFixed(2) }}%</span>
        </template>
      </el-table-column>

      <el-table-column prop="metric" label="维度" width="96">
        <template #default="{ row }">
          <span>{{ metricLabel(row.metric) }}</span>
        </template>
      </el-table-column>

      <el-table-column prop="method" label="检出方法" width="124">
        <template #default="{ row }">
          <el-tag :type="methodTagType(row.method)" size="small" effect="light">
            {{ methodLabel(row.method) }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column label="异常评分" width="138">
        <template #default="{ row }">
          <div class="score-cell tabular-nums">
            <span v-if="row.zScore != null">|Z|={{ Number(row.zScore).toFixed(2) }}</span>
            <span v-if="row.iforestScore != null" class="score-sub">iF={{ Number(row.iforestScore).toFixed(3) }}</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column prop="reason" label="判定说明" min-width="240" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="muted-text">{{ row.reason || '--' }}</span>
        </template>
      </el-table-column>
    </el-table>

    <div v-if="props.total > props.pageSize" class="pagination-row">
      <span class="page-summary tabular-nums">共 {{ props.total }} 条异常记录</span>
      <el-pagination
        layout="prev, pager, next"
        size="small"
        :current-page="props.page"
        :page-size="props.pageSize"
        :total="props.total"
        @current-change="(p: number) => emit('change-page', p)"
      />
    </div>
  </section>
</template>

<style scoped>
.anomaly-card {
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

.method-summary {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.summary-chip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  background: var(--bg-card-subtle);
  border: 1px solid var(--border-subtle);
}

.chip-label {
  font-size: 12px;
  color: var(--text-secondary);
}

.chip-value {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}

.chip-blue {
  color: var(--brand-primary);
}

.chip-danger {
  color: var(--danger-accent);
}

.device-code {
  font-weight: 600;
  color: var(--text-primary);
}

.temp-val {
  font-weight: 600;
  color: var(--temp-accent);
}

.hum-val {
  font-weight: 600;
  color: var(--hum-accent);
}

.sep {
  margin: 0 4px;
  color: var(--text-muted);
}

.score-cell {
  display: flex;
  flex-direction: column;
  gap: 1px;
  font-size: 12px;
  color: var(--text-primary);
}

.score-sub {
  color: var(--text-secondary);
}

.muted-text {
  color: var(--text-secondary);
}

.pagination-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding-top: 4px;
}

.page-summary {
  font-size: 12px;
  color: var(--text-muted);
}

@media (max-width: 900px) {
  .method-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 540px) {
  .method-summary {
    grid-template-columns: 1fr;
  }
}
</style>
