<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { api, Unauthorized, type Session } from './api/telemetry'
import Icon from './components/Icon.vue'
import Workspace from './Workspace.vue'

const session = ref<Session>()
const busy = ref(true)
const error = ref('')
const username = ref('')
const password = ref('')
const stored = localStorage.getItem('theme')
const dark = ref(stored ? stored === 'dark' : matchMedia('(prefers-color-scheme: dark)').matches)
watch(dark, () => {
  document.documentElement.classList.toggle('dark', dark.value)
  localStorage.setItem('theme', dark.value ? 'dark' : 'light')
}, { immediate: true })

function reset(message = '') {
  session.value = undefined
  location.hash = 'login'
  error.value = message
  password.value = ''
}

function expire() {
  if (session.value) reset('登录已过期，请重新登录')
}

async function authenticate(action: 'session' | 'login' | 'logout') {
  busy.value = true
  error.value = ''
  try {
    if (action === 'logout') {
      await api.logout()
      reset()
      return
    }
    session.value = action === 'login' ? await api.login(username.value.trim(), password.value) : await api.session()
    if (action === 'login' || location.hash === '#login') location.hash = 'dashboard'
  } catch (e) {
    if (action === 'session' && e instanceof Unauthorized) reset()
    else error.value = (e as Error).message
  } finally {
    password.value = ''
    busy.value = false
  }
}

onMounted(() => {
  window.addEventListener('session-expired', expire)
  authenticate('session')
})
onUnmounted(() => window.removeEventListener('session-expired', expire))
</script>

<template>
  <Workspace v-if="session" :session :dark @toggle="dark = !dark" @logout="authenticate('logout')" />
  <main v-else class="login">
    <svg class="waves" viewBox="0 0 1440 620" preserveAspectRatio="none" aria-hidden="true">
      <path v-for="i in 40" :key="i" :d="`M-20 ${275 + i * 4} C240 ${-140 + i * 15} 440 ${750 - i * 12} 720 328 S1150 ${-100 + i * 21} 1460 ${320 - i * 4}`"/>
    </svg>
    <button class="round theme" :aria-label="dark ? '切换浅色' : '切换深色'" @click="dark = !dark">
      <Icon :name="dark ? 'sun' : 'moon'" />
    </button>
    <form class="card signin" @submit.prevent="authenticate('login')">
      <div class="brand"><Icon name="wave" /></div>
      <h1>智能硬件数据平台</h1>
      <p>登录后查看设备与环境数据</p>
      <label>账号
        <span><Icon name="user" /><input v-model="username" placeholder="请输入账号" autocomplete="username" required /></span>
      </label>
      <label>密码
        <span><Icon name="lock" /><input v-model="password" type="password" placeholder="请输入密码" autocomplete="current-password" required /></span>
      </label>
      <div v-if="error" class="error" role="alert">{{ error }}</div>
      <button class="primary" :disabled="busy || !username.trim() || !password">{{ busy ? '连接中…' : '登录' }}</button>
    </form>
  </main>
  <button v-if="session && error" class="toast error" @click="error = ''">{{ error }} · 关闭</button>
</template>

<style scoped>
.login { position: relative; display: grid; place-items: center; min-height: 100dvh; padding: 70px 20px; isolation: isolate; }
.waves { position: absolute; width: 100%; height: min(75vh, 780px); fill: none; stroke: var(--accent); opacity: .18; z-index: -1; }
.theme { position: absolute; right: 24px; top: 24px; }
.signin { width: min(416px, 100%); padding: 44px 40px; box-shadow: 0 20px 64px #15375912, 0 1px 4px #1420390a; }
.signin .brand { width: 58px; height: 58px; border-radius: 17px; margin: 0 auto 20px; }
.brand .icon { width: 38px; height: 38px; }
h1, p { text-align: center; }
h1 { font-size: 26px; }
p { margin: 8px 0 28px; }
label { margin-bottom: 18px; }
label span { position: relative; }
label .icon { position: absolute; left: 15px; top: 14px; color: var(--muted); }
input { padding-left: 45px; height: 48px; }
.primary { width: 100%; height: 48px; margin-top: 12px; font-size: 16px; }
@media (max-width: 480px) { .signin { padding: 36px 24px; } }
</style>
