<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { init, use, graphic, type ECharts } from 'echarts/core'
import { LineChart, ScatterChart } from 'echarts/charts'
import { LegendComponent, GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { AnomalyRecord, TelemetryRecord } from '@/api/telemetry'
import { value } from '@/data'

use([LineChart, ScatterChart, CanvasRenderer, LegendComponent, GridComponent, TooltipComponent])
const props = defineProps<{ rows: TelemetryRecord[]; markers: AnomalyRecord[]; dark: boolean }>()
const root = ref<HTMLDivElement>()
let chart: ECharts
let observer: ResizeObserver

// 后端返回北京时间，在不同时区的浏览器上都保留原始钟点。
const time = (date: string) => Date.parse(date.replace(' ', 'T') + 'Z')

function render() {
  const style = getComputedStyle(root.value!)
  const color = (name: string) => style.getPropertyValue('--' + name).trim()
  const muted = color('muted')
  const span = time(props.rows[props.rows.length - 1].recordedAt) - time(props.rows[0].recordedAt)
  const label = (ms: number) => new Date(ms).toISOString().slice(11, span < 360000 ? 19 : 16)
  const axisLabel = { color: muted, fontSize: 13, hideOverlap: true }
  const metrics = [
    { key: 'temperature', label: '温度', unit: '℃', tone: color('blue') },
    { key: 'humidity', label: '湿度', unit: '%', tone: color('teal') }
  ] as const
  const detected = new Map(props.markers.map(m => [m.telemetryId, m]))
  chart.setOption({
    useUTC: true,
    animation: false,
    textStyle: { fontFamily: style.fontFamily },
    tooltip: {
      trigger: 'axis', confine: true, renderMode: 'richText',
      formatter(params: { dataIndex: number; seriesType: string }[]) {
        const line = params.find(p => p.seriesType === 'line')
        if (!line) return ''
        const row = props.rows[line.dataIndex]
        const mark = detected.get(row.id)
        return [row.recordedAt, '温度  ' + value(row.temperature, '℃'), '湿度  ' + value(row.humidity, '%'),
          ...(mark ? ['异常 · ' + mark.grade] : [])].join('\n')
      }
    },
    legend: {
      left: 'left', top: 8, itemWidth: 14, itemHeight: 9, itemGap: 14,
      textStyle: axisLabel, selectedMode: false,
      data: ['温度', '湿度', '异常'].map(name => ({ name, icon: name === '异常' ? 'circle' : 'roundRect' }))
    },
    grid: { left: 2, right: 2, top: 56, bottom: 5, containLabel: true },
    xAxis: {
      type: 'time', min: 'dataMin', max: 'dataMax', minInterval: 1000,
      splitNumber: root.value!.clientWidth < 490 ? 3 : 6,
      axisLine: { show: false }, axisTick: { show: false },
      axisLabel: { ...axisLabel, margin: 14, formatter: label }
    },
    yAxis: metrics.map((m, index) => ({
      type: 'value', scale: true, position: index ? 'right' : 'left', minInterval: 0.1,
      splitNumber: 4, alignTicks: index === 1,
      axisLabel: { ...axisLabel, formatter: (v: number) => Number(v.toFixed(1)) + m.unit },
      splitLine: { show: index === 0, lineStyle: { color: color('line'), type: 'dashed' } }
    })),
    series: [
      ...metrics.map((m, i) => ({
        name: m.label, type: 'line', yAxisIndex: i, symbol: 'circle', symbolSize: 7,
        showSymbol: props.rows.length < 8, color: m.tone,
        data: props.rows.map(r => [time(r.recordedAt), r[m.key]]),
        areaStyle: {
          color: new graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: m.tone + '33' }, { offset: 1, color: m.tone + '00' }
          ])
        }
      })),
      ...metrics.map((m, i) => ({
        name: '异常', type: 'scatter', yAxisIndex: i, color: color('red'), symbolSize: 9, z: 5,
        itemStyle: { borderColor: color('solid'), borderWidth: 1.5, opacity: 1 },
        data: props.rows.filter(r => {
          const marker = detected.get(r.id)
          return marker && (marker.metric === m.key || marker.metric === 'temp_humidity')
        }).map(r => [time(r.recordedAt), r[m.key]])
      }))
    ]
  })
}
watch(() => [props.rows, props.markers, props.dark], render, { flush: 'post' })
onMounted(() => {
  chart = init(root.value!)
  render()
  observer = new ResizeObserver(() => { chart.resize(); render() })
  observer.observe(root.value!)
})
onUnmounted(() => { observer?.disconnect(); chart?.dispose() })
</script>

<template>
  <div ref="root" class="plot" role="img" aria-label="温度使用左轴，湿度使用右轴，红点代表统计异常"></div>
</template>

<style scoped>
.plot { flex: 1; min-height: 248px; }
</style>
