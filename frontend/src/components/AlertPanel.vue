<script setup lang="ts">
import { ref } from 'vue'
import { api } from '@/api/telemetry'
import { alertLabels, useData, value } from '@/data'
import Icon from './Icon.vue'
import Result from './Result.vue'

const props = defineProps<{ id: string; brief?: boolean; admin?: boolean }>()
const filter = ref('')
const { data: rows, state, reload } = useData(
  () => api.alerts(props.id, filter.value, props.brief ? 3 : 50), () => filter.value
)
const stats = props.brief ? undefined : useData(() => api.alertStats(props.id))
const busy = ref(false)
const error = ref('')

async function act(id: number, action: 'ack' | 'resolve') {
  busy.value = true
  error.value = ''
  try {
    await api.act(id, action)
    await Promise.all([reload(), stats?.reload()])
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="card">
    <div class="row">
      <h2>{{ brief ? '最近告警' : '最近 50 条告警' }}</h2>
      <a v-if="brief" href="#alerts">查看全部<Icon name="next" /></a>
      <select v-else v-model="filter" aria-label="筛选告警状态">
        <option value="">全部状态</option>
        <option v-for="(label, key) in alertLabels" :key :value="key">{{ label }}</option>
      </select>
    </div>
    <Result v-if="stats" :state="stats.state">
      <p v-if="stats.data.value">
        今日 {{ stats.data.value.todayCount }} 条，未解决 {{ stats.data.value.unresolvedCount }} 条，其中待确认 {{ stats.data.value.triggeredCount }} 条、已确认 {{ stats.data.value.ackedCount }} 条。
      </p>
    </Result>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <Result :state :empty="!rows?.length && '暂无符合条件的告警'">
      <article v-for="row in rows" :key="row.id">
        <div>
          <h3>
            {{ row.metric === 'temperature' ? '温度' : '湿度' }}超限
            {{ value(row.value, row.metric === 'temperature' ? '℃' : '%') }}
            <small :class="row.status">{{ alertLabels[row.status] }}</small>
          </h3>
          <small>{{ row.triggeredAt }}</small>
          <p v-if="!brief">{{ row.level === 'critical' ? '严重' : '预警' }} · {{ row.message }}
            <template v-if="row.resolvedAt"> · 解决于 {{ row.resolvedAt }}</template>
          </p>
        </div>
        <div v-if="admin && row.status !== 'RESOLVED'" class="actions">
          <button v-if="row.status === 'TRIGGERED'" :disabled="busy" @click="act(row.id, 'ack')">确认</button>
          <button :disabled="busy" @click="act(row.id, 'resolve')">标记已解决</button>
        </div>
      </article>
    </Result>
  </section>
</template>
