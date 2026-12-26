<script setup lang="ts">
import { ref, defineAsyncComponent } from 'vue'
import { api, type DeviceLatest } from '@/api/telemetry'
import { useData, value } from '@/data'
import Icon from './Icon.vue'
import Result from './Result.vue'
import RecentTable from './RecentTable.vue'
import AlertPanel from './AlertPanel.vue'

const HistoryChart = defineAsyncComponent(() => import('./HistoryChart.vue'))
const props = defineProps<{ item: DeviceLatest; dark: boolean }>()
const id = props.item.deviceId
const { data: stats, state: statsState } = useData(() => api.stats(id))
const { data: anomalies, state: anomalyState } = useData(() => api.anomalyStats(id))
const range = ref(30)
const { data: history, state: historyState } = useData(async () => {
  const end = Date.now()
  const start = end - range.value * 60000
  const [rows, markers] = await Promise.all([
    api.history(id, start, end),
    api.anomalies(id, { start, end, size: 200 })
  ])
  return { rows, markers }
}, () => String(range.value))

const metrics = [
  { key: 'temperature', prev: 'prevTemperature', name: '温度', unit: '℃' },
  { key: 'humidity', prev: 'prevHumidity', name: '湿度', unit: '%' }
] as const
function compare(now: number | null, prev: number | null) {
  if (now == null) return '暂无数据'
  if (prev == null) return '首次采集'
  const diff = Number((now - prev).toFixed(1))
  return diff === 0 ? '与上次持平' : '较上次 ' + (diff > 0 ? '↑ ' : '↓ ') + value(Math.abs(diff))
}
</script>

<template>
  <div class="kpis">
    <section v-for="m in metrics" :key="m.key" class="card kpi" :class="m.key">
      <span><Icon :name="m.key" />{{ item.stale || item.status === 'offline' ? '最近' : '当前' }}{{ m.name }}</span>
      <strong>{{ value(item[m.key]) }}<em>{{ m.unit }}</em></strong>
      <small>{{ compare(item[m.key], item[m.prev]) }}</small>
    </section>
    <a href="#alerts" class="card kpi alerts">
      <span><Icon name="bell" />今日告警<Icon name="next" /></span>
      <Result :state="statsState">
        <strong>{{ stats?.todayAlertCount }}<em>条</em></strong>
        <small>未解决 {{ stats?.unresolvedAlertCount }} 条</small>
      </Result>
    </a>
    <a href="#anomalies" class="card kpi anomalies">
      <span><Icon name="wave" />今日异常<Icon name="next" /></span>
      <Result :state="anomalyState">
        <strong>{{ anomalies?.todayCount }}<em>条</em></strong>
        <small>累计优先复核 {{ anomalies?.bothCount }} 条</small>
      </Result>
    </a>
  </div>
  <div class="split">
    <section class="card trends">
      <div class="row">
        <h2>温湿度趋势</h2>
        <div class="switch">
          <button v-for="n in [15, 30, 60]" :key="n" :aria-pressed="n === range" @click="range = n">
            {{ n === 60 ? '1 小时' : n + ' 分钟' }}
          </button>
        </div>
      </div>
      <Result :state="historyState" :empty="!history?.rows.length && '所选时段暂无采集数据'">
        <HistoryChart v-if="history" :rows="history.rows" :markers="history.markers.records" :dark />
        <small v-if="history && history.markers.total > history.markers.records.length">仅标记最近 200 条异常</small>
      </Result>
    </section>
    <section class="card daily">
      <div class="row"><h2>今日统计</h2><small v-if="stats && !statsState.error">{{ stats.sampleCount }} 次采集</small></div>
      <Result :state="statsState" :empty="!stats?.sampleCount && '今天还没有采集数据'">
        <template v-if="stats">
          <div v-for="m in metrics" :key="m.key" :class="m.key">
            <h3><Icon :name="m.key" />{{ m.name }}（{{ m.unit }}）</h3>
            <dl>
              <div><dt>最低</dt><dd>{{ value(m.key === 'temperature' ? stats.minTemperature : stats.minHumidity) }}</dd></div>
              <div><dt>平均</dt><dd>{{ value(m.key === 'temperature' ? stats.avgTemperature : stats.avgHumidity) }}</dd></div>
              <div><dt>最高</dt><dd>{{ value(m.key === 'temperature' ? stats.maxTemperature : stats.maxHumidity) }}</dd></div>
            </dl>
          </div>
        </template>
      </Result>
    </section>
  </div>
  <div class="split">
    <RecentTable :id brief />
    <AlertPanel :id brief />
  </div>
</template>

<style scoped>
.kpis { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--gap); }
.kpi { display: grid; gap: 8px; }
.kpi span, h3 { display: flex; align-items: center; gap: 9px; font-weight: 550; }
.kpi span .icon:first-child, h3 .icon { color: var(--tone); }
.kpi span .icon:last-child:not(:only-child) { margin-left: auto; color: var(--muted); width: 15px; }
strong { font-size: clamp(29px, 2.75vw, 40px); font-weight: 600; letter-spacing: -.035em; line-height: 1.2; }
em { margin-left: 6px; font-size: 17px; font-weight: 500; font-style: normal; color: var(--muted); }
.split { display: grid; gap: var(--gap); grid-template-columns: minmax(0, 2fr) minmax(300px, 1fr); }
.temperature { --tone: var(--blue); }
.humidity { --tone: var(--teal); }
.alerts { --tone: var(--amber); }
.anomalies { --tone: var(--red); }
.trends, .daily { display: flex; flex-direction: column; min-height: 332px; }
.daily > div:not(.row,.message) { flex: 1; display: grid; align-content: center; padding: 16px 0; gap: 14px; }
.daily .humidity { border-top: 1px solid var(--line); padding-bottom: 0 !important; }
dl { display: grid; grid-template-columns: repeat(3, 1fr); margin: 0; }
dl div:nth-child(2) { text-align: center; }
dl div:last-child { text-align: right; }
dt { color: var(--muted); font-size: 13px; }
dd { font-size: 21px; font-weight: 600; margin: 2px 0 0; }
@media (max-width: 1080px) {
  .split { grid-template-columns: minmax(0, 1fr); }
  .daily { min-height: 0; }
}
@media (max-width: 740px) {
  .kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .kpi span { gap: 6px; }
  .trends .row { gap: 8px; }
}
</style>
