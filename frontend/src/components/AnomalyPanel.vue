<script setup lang="ts">
import { ref, watch } from 'vue'
import { api } from '@/api/telemetry'
import { methodLabels, useData, value } from '@/data'
import Result from './Result.vue'
const props = defineProps<{ id: string }>()
const method = ref('')
const page = ref(1)
watch(method, () => page.value = 1)
const { data: items, state } = useData(
  () => api.anomalies(props.id, { method: method.value, page: page.value, size: 10 }),
  () => method.value + page.value
)
const { data: stats, state: statsState } = useData(() => api.anomalyStats(props.id))
</script>

<template>
  <section class="card">
    <h2>检测概况</h2>
    <Result :state="statsState">
      <p v-if="stats">今日 {{ stats.todayCount }} 条，累计 {{ stats.totalCount }} 条。其中双法命中 {{ stats.bothCount }} 条，建议优先复核。仅固定 3σ 命中 {{ stats.threeSigmaCount }} 条，仅孤立森林命中 {{ stats.isolationForestCount }} 条，建议观察。</p>
      <small v-if="stats">检测窗口为最近 {{ stats.windowSize }} 条历史记录，至少需要 {{ stats.minSamples }} 条样本。</small>
    </Result>
  </section>
  <section class="card">
    <div class="row">
      <h2>异常记录</h2>
      <select v-model="method" aria-label="筛选检测方法">
        <option value="">全部方法</option>
        <option v-for="(label, key) in methodLabels" :key :value="key">{{ label }}</option>
      </select>
    </div>
    <Result :state :empty="!items?.records.length && '暂无符合条件的异常记录'">
      <article v-for="item in items?.records" :key="item.id">
        <div>
          <h3>
            <span :class="item.method === 'BOTH' ? 'TRIGGERED' : 'ACKED'">{{ item.grade }}</span>
            {{ methodLabels[item.method] }} · {{ value(item.temperature, '℃') }} · {{ value(item.humidity, '%') }}
          </h3>
          <small>{{ item.recordedAt }}</small>
          <p>{{ item.reason }}</p>
        </div>
      </article>
      <div v-if="items && items.totalPages > 1" class="row">
        <button class="secondary" :disabled="page === 1" @click="page--">上一页</button>
        第 {{ page }} / {{ items.totalPages }} 页
        <button class="secondary" :disabled="page === items.totalPages" @click="page++">下一页</button>
      </div>
    </Result>
  </section>
</template>
