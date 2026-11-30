<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import type { TelemetryRecord } from '@/api/telemetry'

export type RangePreset = '1h' | '6h' | '24h' | 'custom'

const props = defineProps<{
  records: TelemetryRecord[]
  rangePreset: RangePreset
  customRange: [string, string] | null
  isDark: boolean
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'change-preset', preset: RangePreset): void
  (e: 'change-custom', range: [string, string] | null): void
  (e: 'query-custom'): void
}>()

const chartContainer = ref<HTMLDivElement | null>(null)
let chartInstance: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null

function renderChart() {
  if (!chartInstance) return

  const dark = props.isDark
  const textColor = dark ? '#94a3b8' : '#64748b'
  const gridLineColor = dark ? 'rgba(148, 163, 184, 0.14)' : 'rgba(148, 163, 184, 0.22)'
  const tooltipBg = dark ? 'rgba(15, 23, 42, 0.94)' : 'rgba(255, 255, 255, 0.96)'
  const tooltipBorder = dark ? '#334155' : '#e2e8f0'
  const tooltipText = dark ? '#f1f5f9' : '#0f172a'

  const times = props.records.map((r) => {
    // 展示 HH:mm:ss 或 MM-DD HH:mm，兼顾短周期与 24h 曲线可读性
    return props.rangePreset === '1h' ? r.recordedAt.slice(11, 19) : r.recordedAt.slice(5, 19)
  })
  const temps = props.records.map((r) => r.temperature)
  const hums = props.records.map((r) => r.humidity)

  const option: echarts.EChartsOption = {
    animationDuration: 350,
    tooltip: {
      trigger: 'axis',
      backgroundColor: tooltipBg,
      borderColor: tooltipBorder,
      borderWidth: 1,
      textStyle: { color: tooltipText, fontSize: 13 },
      axisPointer: {
        type: 'cross',
        lineStyle: { color: dark ? '#475569' : '#cbd5e1' }
      }
    },
    legend: {
      top: 4,
      right: 12,
      textStyle: { color: textColor, fontSize: 12 },
      data: ['温度 (°C)', '湿度 (%RH)']
    },
    grid: {
      top: 42,
      left: 52,
      right: 54,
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
        nameTextStyle: { color: '#f97316', fontSize: 12, padding: [0, 0, 0, 8] },
        scale: true,
        axisLabel: { color: textColor, formatter: '{value}°' },
        splitLine: { lineStyle: { color: gridLineColor, type: 'dashed' } }
      },
      {
        type: 'value',
        name: '湿度 (%RH)',
        nameTextStyle: { color: '#0ea5e9', fontSize: 12, padding: [0, 8, 0, 0] },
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
              backgroundColor: dark ? '#1e293b' : '#f1f5f9',
              fillerColor: 'rgba(37, 99, 235, 0.2)',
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
        itemStyle: { color: '#f97316' },
        lineStyle: { width: 2.5, color: '#f97316' },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(249, 115, 22, 0.24)' },
            { offset: 1, color: 'rgba(249, 115, 22, 0.01)' }
          ])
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
        itemStyle: { color: '#0ea5e9' },
        lineStyle: { width: 2.5, color: '#0ea5e9' },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(14, 165, 233, 0.22)' },
            { offset: 1, color: 'rgba(14, 165, 233, 0.01)' }
          ])
        }
      }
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
  () => [props.records, props.isDark, props.rangePreset],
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
  padding: 20px 22px;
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
  font-weight: 700;
  color: var(--text-primary);
}

.section-sub {
  font-size: 12px;
  color: var(--text-muted);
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
  border-radius: 10px;
  background: var(--bg-card-subtle);
  border: 1px solid var(--border-subtle);
}

.preset-btn {
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 500;
  padding: 6px 12px;
  border-radius: 7px;
  cursor: pointer;
  transition: all 0.2s ease;
}

.preset-btn:hover {
  color: var(--text-primary);
}

.preset-btn.active {
  background: var(--bg-card);
  color: var(--brand-primary);
  font-weight: 600;
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.12);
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
  height: 360px;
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
    height: 290px;
  }
}
</style>
