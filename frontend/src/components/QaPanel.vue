<script setup lang="ts">
import { computed, ref } from 'vue'
import { askQa, type QaResponse } from '@/api/telemetry'

const props = defineProps<{
  selectedDeviceId: string
}>()

interface QaTurn {
  id: number
  question: string
  response: QaResponse
  askedAt: string
}

const questionInput = ref('')
const asking = ref(false)
const errorMsg = ref<string | null>(null)
const history = ref<QaTurn[]>([])
let seq = 1

const deviceLabel = computed(() => props.selectedDeviceId || 'DEV-001')

const quickQuestions = computed(() => [
  `${deviceLabel.value}现在温度多少`,
  `${deviceLabel.value}现在湿度多少`,
  '今天最高温和最低温',
  '最近告警',
  '哪些设备在线/离线',
  `${deviceLabel.value}最近一次上报时间`,
  '最近异常检测情况'
])

function intentLabel(intent: string, hasData: boolean): string {
  if (intent === 'UNSUPPORTED') return '超出模板范围'
  const map: Record<string, string> = {
    CURRENT_READING: '实时温湿度',
    TODAY_EXTREMES: '今日极值统计',
    RECENT_ALERTS: '告警查询',
    DEVICE_STATUS: '设备在线状态',
    LAST_REPORT_TIME: '最近上报时间',
    RECENT_ANOMALIES: '异常检测查询'
  }
  const base = map[intent] ?? intent
  return hasData ? base : `${base} · 暂无数据`
}

function intentTagType(res: QaResponse): 'primary' | 'warning' | 'info' {
  if (!res.matched) return 'info'
  return res.hasData ? 'primary' : 'warning'
}

function nowTimeString(): string {
  const d = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

async function submitQuestion(raw?: string) {
  const text = (raw ?? questionInput.value).trim()
  if (!text || asking.value) return

  questionInput.value = text
  asking.value = true
  errorMsg.value = null

  try {
    const response = await askQa(text, props.selectedDeviceId || undefined)
    history.value.unshift({
      id: seq++,
      question: text,
      response,
      askedAt: nowTimeString()
    })
    if (history.value.length > 6) {
      history.value = history.value.slice(0, 6)
    }
    questionInput.value = ''
  } catch (err: unknown) {
    errorMsg.value = err instanceof Error ? err.message : '问答请求失败'
  } finally {
    asking.value = false
  }
}

function clearHistory() {
  history.value = []
  errorMsg.value = null
}
</script>

<template>
  <section id="qa-section" class="panel-card qa-card">
    <div class="section-header">
      <div>
        <h2 class="section-title">受限数据问答</h2>
        <p class="section-sub">
          基于确定性规则模板解析，仅回答平台数据库真实数据；无法解析或暂无数据时如实说明，不接入大模型、不编造
        </p>
      </div>

      <el-button
        v-if="history.length > 0"
        size="small"
        plain
        @click="clearHistory"
      >
        清空记录
      </el-button>
    </div>

    <div class="quick-chips" aria-label="快捷提问模板">
      <button
        v-for="q in quickQuestions"
        :key="q"
        type="button"
        class="chip-btn"
        :disabled="asking"
        @click="submitQuestion(q)"
      >
        {{ q }}
      </button>
    </div>

    <form class="qa-input-row" @submit.prevent="submitQuestion()">
      <el-input
        v-model="questionInput"
        :placeholder="`输入问题，例如：${deviceLabel}现在温度多少、今天最高温、最近告警、哪些设备在线...`"
        clearable
        :disabled="asking"
        class="qa-input"
      />
      <el-button
        type="primary"
        :loading="asking"
        :disabled="!questionInput.trim()"
        native-type="submit"
        class="qa-submit-btn"
      >
        查询回答
      </el-button>
    </form>

    <el-alert
      v-if="errorMsg"
      :title="errorMsg"
      type="error"
      show-icon
      closable
      @close="errorMsg = null"
    />

    <div v-if="history.length > 0" class="qa-results">
      <article v-for="turn in history" :key="turn.id" class="qa-turn">
        <div class="qa-turn-head">
          <div class="qa-question">
            <span class="qa-badge-q">问</span>
            <span class="qa-question-text">{{ turn.question }}</span>
          </div>
          <div class="qa-turn-meta">
            <el-tag :type="intentTagType(turn.response)" size="small" effect="light">
              {{ intentLabel(turn.response.intent, turn.response.hasData) }}
            </el-tag>
            <span class="qa-time tabular-nums">{{ turn.askedAt }}</span>
          </div>
        </div>
        <div class="qa-answer">
          <span class="qa-badge-a" :class="{ muted: !turn.response.matched }">答</span>
          <p class="qa-answer-text">{{ turn.response.answer }}</p>
        </div>
      </article>
    </div>

    <div v-else class="qa-placeholder">
      点击上方快捷问题或直接输入自然语言问题，系统将实时查询 MySQL 遥测、设备、告警与异常检测表并给出准确答复。
    </div>
  </section>
</template>

<style scoped>
.qa-card {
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

.quick-chips {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.chip-btn {
  border: 1px solid var(--border-control);
  background: var(--bg-control);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 500;
  padding: 5px 12px;
  border-radius: 999px;
  cursor: pointer;
  transition: border-color 0.18s var(--ease-apple),
    color 0.18s var(--ease-apple),
    background-color 0.18s var(--ease-apple);
}

.chip-btn:hover:not(:disabled) {
  background: var(--bg-control-hover);
  border-color: var(--brand-primary);
  color: var(--brand-primary);
}

.chip-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.qa-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.qa-input {
  flex: 1;
}

.qa-submit-btn {
  flex-shrink: 0;
  padding: 0 18px;
}

.qa-results {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.qa-turn {
  padding: 14px 16px;
  border-radius: var(--radius-md);
  background: var(--bg-card-subtle);
  border: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.qa-turn-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.qa-question {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.qa-question-text {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}

.qa-turn-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.qa-time {
  font-size: 12px;
  color: var(--text-muted);
}

.qa-answer {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.qa-badge-q,
.qa-badge-a {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  border-radius: 7px;
  font-size: 12px;
  font-weight: 600;
  flex-shrink: 0;
}

.qa-badge-q {
  background: var(--brand-soft);
  color: var(--brand-primary);
}

.qa-badge-a {
  background: var(--online-soft);
  color: var(--online-accent);
  margin-top: 1px;
}

.qa-badge-a.muted {
  background: var(--bg-control);
  color: var(--text-secondary);
}

.qa-answer-text {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.6;
  color: var(--text-primary);
  word-break: break-word;
}

.qa-placeholder {
  padding: 14px 16px;
  border-radius: var(--radius-md);
  background: var(--bg-card-subtle);
  border: 1px dashed var(--border-control);
  font-size: 13px;
  color: var(--text-secondary);
}

@media (max-width: 640px) {
  .qa-input-row {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
