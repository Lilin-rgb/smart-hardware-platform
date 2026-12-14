<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import type { AnomalyRecord, TelemetryRecord } from '@/api/telemetry'

export type RangePreset = '1h' | '6h' | '24h' | 'custom'

const props = withDefaults(
  defineProps<{
    records: TelemetryRecord[]
    anomalies?: AnomalyRecord[]
    rangePreset: RangePreset
    customRange: [string, string] | null
    isDark: boolean
    loading: boolean
  }>(),
  {
    anomalies: () => []
  }
)

const emit = defineEmits<{
  (e: 'change-preset', preset: RangePreset): void
  (e: 'change-custom', range: [string, string] | null): void
  (e: 'query-custom'): void
}>()

const chartContainer = ref<HTMLDivElement | null>(null)
let chartInstance: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null

function methodZh(method: string): string {
  if (method === 'BOTH') return '3σ + 孤立森林'
  if (method === 'ISOLATION_FOREST') return '孤立森林'
  return '固定 3σ'
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

const matchedAnomalyCount = computed(() => {
  if (!props.anomalies.length || !props.records.length) return 0
  const byTime = new Set(props.records.map((r) => r.recordedAt))
  const byId = new Set(props.records.map((r) => r.id))
  return props.anomalies.filter(
    (a) => (a.telemetryId != null && byId.has(a.telemetryId)) || byTime.has(a.recordedAt)
  ).length
})

function renderChart() {
  if (!chartInstance) return

  const dark = props.isDark
  const textColor = dark ? '#98989d' : '#86868b'
  const gridLineColor = dark ? 'rgba(255, 255, 255, 0.08)' : 'rgba(0, 0, 0, 0.06)'
  const tooltipBg = dark ? 'rgba(28, 28, 30, 0.9)' : 'rgba(255, 255, 255, 0.92)'
  const tooltipBorder = dark ? 'rgba(255, 255, 255, 0.14)' : 'rgba(0, 0, 0, 0.08)'
  const tooltipText = dark ? '#f5f5f7' : '#1d1d1f'
  const axisPointerColor = dark ? 'rgba(255, 255, 255, 0.24)' : 'rgba(0, 0, 0, 0.16)'
  const tempColor = '#ff9500'
  const humColor = dark ? '#64d2ff' : '#0a84ff'
  const anomalyColor = dark ? '#ff6961' : '#ff3b30'
  const tempAreaColor = dark ? 'rgba(255, 149, 0, 0.12)' : 'rgba(255, 149, 0, 0.1)'
  const humAreaColor = dark ? 'rgba(100, 210, 255, 0.12)' : 'rgba(10, 132, 255, 0.09)'

  const times = props.records.map((r) => {
    // 展示 HH:mm:ss 或 MM-DD HH:mm，兼顾短周期与 24h 曲线可读性
    return props.rangePreset === '1h' ? r.recordedAt.slice(11, 19) : r.recordedAt.slice(5, 19)
  })
  const temps = props.records.map((r) => r.temperature)
  const hums = props.records.map((r) => r.humidity)

  // 将异常检测结果与当前历史采样点按 telemetryId 或 recordedAt 对齐，便于曲线打点标注
  const anomalyByTelemetryId = new Map<number, AnomalyRecord>()
  const anomalyByTime = new Map<string, AnomalyRecord>()
  for (const a of props.anomalies) {
    if (a.telemetryId != null) {
      anomalyByTelemetryId.set(a.telemetryId, a)
    }
    anomalyByTime.set(a.recordedAt, a)
  }

  const anomalyByIndex = new Map<number, AnomalyRecord>()
  const tempAnomalyPoints: [number, number][] = []
  const humAnomalyPoints: [number, number][] = []

  props.records.forEach((rec, idx) => {
    const matched = anomalyByTelemetryId.get(rec.id) ?? anomalyByTime.get(rec.recordedAt)
    if (!matched) return
    anomalyByIndex.set(idx, matched)
    if (matched.metric === 'humidity') {
      humAnomalyPoints.push([idx, rec.humidity])
    } else {
      tempAnomalyPoints.push([idx, rec.temperature])
    }
  })

  const hasAnyAnomalies = tempAnomalyPoints.length > 0 || humAnomalyPoints.length > 0

  const option: echarts.EChartsOption = {
    animationDuration: 350,
    tooltip: {
      trigger: 'axis',
      backgroundColor: tooltipBg,
      borderColor: tooltipBorder,
      borderWidth: 1,
      textStyle: { color: tooltipText, fontSize: 13 },
      extraCssText:
        'backdrop-filter: blur(20px) saturate(180%); -webkit-backdrop-filter: blur(20px) saturate(180%); border-radius: 12px; box-shadow: 0 8px 32px rgba(0, 0, 0, 0.12); max-width: 340px; white-space: normal;',
      axisPointer: {
        type: 'cross',
        lineStyle: { color: axisPointerColor }
      },
      formatter: (params: unknown) => {
        const list = Array.isArray(params) ? params : [params]
        if (list.length === 0) return ''
        const first = list[0] as { dataIndex?: number; axisValueLabel?: string }
        const idx = typeof first.dataIndex === 'number' ? first.dataIndex : -1
        const rec = idx >= 0 ? props.records[idx] : undefined
        const header = rec ? rec.recordedAt : (first.axisValueLabel ?? '')

        const lines: string[] = [
          `<div style="font-weight:600;margin-bottom:6px;font-variant-numeric:tabular-nums;">${escapeHtml(header)}</div>`
        ]
        if (rec) {
          lines.push(
            `<div style="display:flex;justify-content:space-between;gap:14px;">` +
              `<span><span style="display:inline-block;width:8px;height:8px;border-radius:50%;background:${tempColor};margin-right:6px;"></span>温度</span>` +
              `<strong style="font-variant-numeric:tabular-nums;">${Number(rec.temperature).toFixed(2)} °C</strong>` +
              `</div>`
          )
          lines.push(
            `<div style="display:flex;justify-content:space-between;gap:14px;margin-top:2px;">` +
              `<span><span style="display:inline-block;width:8px;height:8px;border-radius:50%;background:${humColor};margin-right:6px;"></span>湿度</span>` +
              `<strong style="font-variant-numeric:tabular-nums;">${Number(rec.humidity).toFixed(2)} %RH</strong>` +
              `</div>`
          )
        }
        const anomaly = idx >= 0 ? anomalyByIndex.get(idx) : undefined
        if (anomaly) {
          lines.push(
            `<div style="margin-top:8px;padding-top:6px;border-top:1px solid ${tooltipBorder};color:${anomalyColor};font-size:12px;line-height:1.45;">` +
              `<div style="font-weight:600;margin-bottom:2px;">异常点（${escapeHtml(methodZh(anomaly.method))}）</div>` +
              `<div style="color:${tooltipText};opacity:0.88;">${escapeHtml(anomaly.reason)}</div>` +
              `</div>`
          )
        }
        return lines.join('')
      }
    },
    // 图例顶部居中独立占位，配合 grid.top=64 与双 Y 轴轴名彻底分离，避免与右 Y 轴「湿度 (%RH)」重叠
    legend: {
      top: 2,
      left: 'center',
      itemGap: 20,
      textStyle: { color: textColor, fontSize: 12 },
      data: hasAnyAnomalies ? ['温度 (°C)', '湿度 (%RH)', '异常点'] : ['温度 (°C)', '湿度 (%RH)']
    },
    grid: {
      top: 64,
      left: 58,
      right: 64,
      bottom: props.records.length > 40 ? 52 : 30
    },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: times,
      axisLine: { lineStyle: { color: gridLineColor } },
      axisLabel: { color: textColor, fontSize: 11 }
    },
    yAxis: [
      {
        type: 'value',
        name: '温度 (°C)',
        nameGap: 16,
        nameTextStyle: { color: tempColor, fontSize: 12, align: 'left', padding: [0, 0, 0, -24] },
        scale: true,
        axisLabel: { color: textColor, formatter: '{value}°' },
        splitLine: { lineStyle: { color: gridLineColor, type: 'dashed' } }
      },
      {
        type: 'value',
        name: '湿度 (%RH)',
        nameGap: 16,
        nameTextStyle: { color: humColor, fontSize: 12, align: 'right', padding: [0, -24, 0, 0] },
        min: 0,
        max: 100,
        axisLabel: { color: textColor, formatter: '{value}%' },
        splitLine: { show: false }
      }
    ],
    dataZoom:
      props.records.length > 40
        ? [
            { type: 'inside', start: 0, end: 100 },
            {
              type: 'slider',
              height: 18,
              bottom: 6,
              borderColor: 'transparent',
              backgroundColor: dark ? 'rgba(255, 255, 255, 0.06)' : 'rgba(0, 0, 0, 0.04)',
              fillerColor: 'rgba(0, 113, 227, 0.15)',
              textStyle: { color: textColor }
            }
          ]
        : [],
    series: [
      {
        name: '温度 (°C)',
        type: 'line',
        yAxisIndex: 0,
        smooth: 0.3,
        showSymbol: props.records.length <= 30,
        symbolSize: 6,
        data: temps,
        itemStyle: { color: tempColor },
        lineStyle: { width: 2.5, color: tempColor },
        areaStyle: {
          color: tempAreaColor
        }
      },
      {
        name: '湿度 (%RH)',
        type: 'line',
        yAxisIndex: 1,
        smooth: 0.3,
        showSymbol: props.records.length <= 30,
        symbolSize: 6,
        data: hums,
        itemStyle: { color: humColor },
        lineStyle: { width: 2.5, color: humColor },
        areaStyle: {
          color: humAreaColor
        }
      },
      ...(hasAnyAnomalies
        ? [
            {
              name: '异常点',
              type: 'scatter' as const,
              yAxisIndex: 0,
              z: 10,
              symbol: 'diamond',
              symbolSize: 11,
              data: tempAnomalyPoints,
              itemStyle: {
                color: anomalyColor,
                borderColor: dark ? '#1c1c1e' : '#ffffff',
                borderWidth: 2
              }
            },
            ...(humAnomalyPoints.length > 0
              ? [
                  {
                    name: '异常点',
                    type: 'scatter' as const,
                    yAxisIndex: 1,
                    z: 10,
                    symbol: 'diamond',
                    symbolSize: 11,
                    data: humAnomalyPoints,
                    itemStyle: {
                      color: anomalyColor,
                      borderColor: dark ? '#1c1c1e' : '#ffffff',
                      borderWidth: 2
                    }
                  }
                ]
              : [])
          ]
        : [])
    ]
  }

  chartInstance.setOption(option, true)
}

onMounted(() => {
  if (!chartContainer.value) return
  chartInstance = echarts.init(chartContainer.value)
  renderChart()

  resizeObserver = new ResizeObserver(() => {
    chartInstance?.resize()
  })
  resizeObserver.observe(chartContainer.value)
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  chartInstance?.dispose()
  chartInstance = null
})

watch(
  () => [props.records, props.anomalies, props.isDark, props.rangePreset],
  () => renderChart(),
  { deep: false }
)

const presets: { key: RangePreset; label: string }[] = [
  { key: '1h', label: '近 1 小时' },
  { key: '6h', label: '近 6 小时' },
  { key: '24h', label: '近 24 小时' },
  { key: 'custom', label: '自定义' }
]
</script>

<template>
  <section class="panel-card chart-card">
    <div class="chart-header">
      <div>
        <h2 class="section-title">温湿度历史趋势曲线</h2>
        <span class="section-sub tabular-nums">
          双轴实时监测 · 当前区间共 {{ records.length }} 个采样点
          <template v-if="matchedAnomalyCount > 0">
            · <strong class="anomaly-sub-accent">标记 {{ matchedAnomalyCount }} 个异常点</strong>
          </template>
        </span>
      </div>

      <div class="range-controls">
        <div class="preset-group">
          <button
            v-for="item in presets"
            :key="item.key"
            type="button"
            class="preset-btn"
            :class="{ active: rangePreset === item.key }"
            @click="emit('change-preset', item.key)"
          >
            {{ item.label }}
          </button>
        </div>

        <div v-if="rangePreset === 'custom'" class="custom-picker">
          <el-date-picker
            :model-value="customRange ?? undefined"
            type="datetimerange"
            range-separator="至"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            value-format="YYYY-MM-DD HH:mm:ss"
            size="small"
            @update:model-value="(val: [string, string] | null) => emit('change-custom', val)"
          />
          <el-button type="primary" size="small" :loading="loading" @click="emit('query-custom')">
            查询
          </el-button>
        </div>
      </div>
    </div>

    <div class="chart-stage">
      <div ref="chartContainer" class="chart-canvas" />
      <div v-if="!loading && records.length === 0" class="chart-empty">
        所选时间范围内暂无遥测数据，请确认模拟设备已启动或扩大查询时间范围。
      </div>
    </div>
  </section>
</template>

<style scoped>
.chart-card {
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.chart-header {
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
  font-size: 13px;
  color: var(--text-muted);
}

.anomaly-sub-accent {
  color: var(--danger-accent);
  font-weight: 600;
}

.range-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.preset-group {
  display: inline-flex;
  padding: 3px;
  border-radius: var(--radius-md);
  background: var(--bg-card-subtle);
  border: 1px solid var(--border-subtle);
}

.preset-btn {
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  padding: 6px 12px;
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: background-color 0.18s var(--ease-apple),
    color 0.18s var(--ease-apple),
    box-shadow 0.18s var(--ease-apple);
}

.preset-btn:hover {
  color: var(--text-primary);
}

.preset-btn.active {
  background: var(--bg-segmented-active);
  color: var(--text-segmented-active);
  font-weight: 600;
  box-shadow: var(--shadow-segmented);
}

.custom-picker {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.chart-stage {
  position: relative;
  width: 100%;
  height: 370px;
}

.chart-canvas {
  width: 100%;
  height: 100%;
}

.chart-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  color: var(--text-muted);
  pointer-events: none;
  text-align: center;
  padding: 0 24px;
}

@media (max-width: 640px) {
  .chart-stage {
    height: 300px;
  }
}
</style>
