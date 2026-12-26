<script setup lang="ts">
import { ref } from 'vue'
import { api, type QaResponse } from '@/api/telemetry'
import Result from './Result.vue'

const props = defineProps<{ id: string }>()
const question = ref('')
const answer = ref<QaResponse>()
const state = ref({ loading: false, error: '' })
const examples = ['现在温湿度多少', '今天最高温和最低温', '最近一次上报时间', '哪些设备在线', '最近告警', '最近异常检测情况']

async function ask(text: string) {
  if (!text || state.value.loading) return
  question.value = text
  state.value = { loading: true, error: '' }
  try {
    answer.value = await api.ask(props.id, text)
  } catch (e) {
    state.value.error = (e as Error).message
  } finally {
    state.value.loading = false
  }
}
</script>

<template>
  <section class="card">
    <h2>查询监测数据</h2>
    <p>按固定问题模板查询平台记录。可在问题中写明设备编号，限定告警或异常的查询范围。</p>
    <form class="row" @submit.prevent="ask(question)">
      <input v-model.trim="question" required maxlength="256" aria-label="问题" placeholder="例如，今天最高温是多少？" />
      <button class="primary" :disabled="!question || state.loading">提问</button>
    </form>
    <div class="actions">
      <button v-for="example in examples" :key="example" :disabled="state.loading" @click="ask(example)">{{ example }}</button>
    </div>
  </section>
  <section class="card">
    <h2>查询结果</h2>
    <Result :state :empty="!answer && '输入问题或选择上方示例开始查询'">
      <article v-if="answer">
        <div><h3>{{ answer.question }}</h3><p>{{ answer.answer }}</p></div>
      </article>
    </Result>
  </section>
</template>

<style scoped>
form { margin: 20px 0; flex-wrap: nowrap; }
form input { flex: 1; }
article p { white-space: pre-line; }
</style>
