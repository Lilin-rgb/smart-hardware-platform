<script setup lang="ts">
import { ref } from 'vue'
import { api } from '@/api/telemetry'
import { useData, value } from '@/data'
import Icon from './Icon.vue'
import Result from './Result.vue'

const props = defineProps<{ id: string; brief?: boolean }>()
const { data: rows, state } = useData(() => api.recent(props.id, props.brief ? 5 : 50))
const busy = ref(false)
const error = ref('')

async function download() {
  busy.value = true
  error.value = ''
  try {
    const blob = await api.export(props.id)
    const link = document.createElement('a')
    link.download = props.id + '-近一小时.xlsx'
    link.href = URL.createObjectURL(blob)
    link.click()
    setTimeout(() => URL.revokeObjectURL(link.href), 5000)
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
      <h2>{{ brief ? '最近记录' : '最近 50 条采集记录' }}</h2>
      <a v-if="brief" href="#records">查看全部<Icon name="next" /></a>
      <button v-else class="secondary" :disabled="busy" @click="download">
        <Icon name="download" />{{ busy ? '正在导出…' : '导出近一小时' }}
      </button>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <Result :state :empty="!rows?.length && '暂无采集记录'">
      <table>
        <thead><tr><th>采集时间</th><th>温度</th><th>湿度</th><th v-if="!brief">入库时间</th></tr></thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td>{{ row.recordedAt }}</td>
            <td>{{ value(row.temperature, '℃') }}</td>
            <td>{{ value(row.humidity, '%') }}</td>
            <td v-if="!brief">{{ row.createdAt }}</td>
          </tr>
        </tbody>
      </table>
    </Result>
  </section>
</template>
