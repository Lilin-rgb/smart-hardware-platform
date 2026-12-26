<script setup lang="ts">
import { computed, onMounted, onUnmounted, provide, ref, watch } from 'vue'
import { api, type Session } from './api/telemetry'
import { readingState, refreshKey, useData } from './data'
import Icon from './components/Icon.vue'
import Result from './components/Result.vue'
import Dashboard from './components/Dashboard.vue'
import AlertPanel from './components/AlertPanel.vue'
import AnomalyPanel from './components/AnomalyPanel.vue'
import DeviceManager from './components/DeviceManager.vue'
import RecentTable from './components/RecentTable.vue'
import QaPanel from './components/QaPanel.vue'
import AuditPanel from './components/AuditPanel.vue'

const props = defineProps<{ session: Session; dark: boolean }>()
defineEmits(['logout', 'toggle'])
const pages = [
  { id: 'dashboard', title: '监控概览', icon: 'grid' },
  { id: 'alerts', title: '告警中心', icon: 'bell' },
  { id: 'anomalies', title: '异常检测', icon: 'wave' },
  { id: 'records', title: '最近记录', icon: 'history' },
  { id: 'devices', title: '设备管理', icon: 'chip' },
  { id: 'qa', title: '数据问答', icon: 'chat' },
  { id: 'audit', title: '操作日志', icon: 'log' }
] as const
const nav = pages.filter(item => item.id !== 'audit' || props.session.admin)
const currentPage = () => nav.find(item => '#' + item.id === location.hash) ?? pages[0]
const page = ref(currentPage())
const menu = ref(false)
const refresh = ref(0)
provide(refreshKey, refresh)
const { data: devices, state } = useData(api.devices, undefined, refresh)
const { data: status, state: connection } = useData(api.status, undefined, refresh)
const selected = ref('')
const selectedDevice = computed(() => devices.value?.find(item => item.deviceId === selected.value))
const scoped = computed(() => !['devices', 'audit'].includes(page.value.id))

watch(devices, items => {
  if (!selectedDevice.value && items) selected.value = (items.find(d => d.status === 'online') ?? items[0])?.deviceId ?? ''
})

function navigate() {
  page.value = currentPage()
  menu.value = false
  window.scrollTo(0, 0)
}

function onVisibility() {
  if (!document.hidden) refresh.value++
}

let timer: number
onMounted(() => {
  timer = window.setInterval(onVisibility, 5000)
  window.addEventListener('hashchange', navigate)
  document.addEventListener('visibilitychange', onVisibility)
})
onUnmounted(() => {
  clearInterval(timer)
  window.removeEventListener('hashchange', navigate)
  document.removeEventListener('visibilitychange', onVisibility)
})
</script>

<template>
  <div class="shell" @keydown.esc="menu = false">
    <button v-if="menu" class="shade" aria-label="关闭菜单" @click="menu = false"></button>
    <aside :class="{ open: menu }">
      <div class="wordmark"><span class="brand"><Icon name="wave" /></span>智能硬件平台</div>
      <nav>
        <a v-for="item in nav" :key="item.id" :href="'#' + item.id" :aria-current="page.id === item.id ? 'page' : undefined" @click="menu = false">
          <Icon :name="item.icon" />{{ item.title }}
        </a>
      </nav>
      <div class="connections">
        <Result :state="connection">
          <template v-if="status">
            <div><i :class="{ ok: status.mqttConnected }"></i>MQTT {{ status.mqttConnected ? '已连接' : '未连接' }}</div>
            <div><i :class="{ ok: status.redisConnected }"></i>Redis {{ status.redisConnected ? '已连接' : '未连接' }}</div>
          </template>
        </Result>
      </div>
      <div class="profile">
        <span class="avatar"><Icon name="user" /></span>
        <span>{{ session.user }}<small>{{ session.admin ? '管理员' : '只读用户' }}</small></span>
        <button aria-label="退出登录" title="退出登录" @click="$emit('logout')"><Icon name="exit" /></button>
      </div>
    </aside>
    <main class="main">
      <header>
        <button class="round mobile" aria-label="打开菜单" @click="menu = true"><Icon name="menu" /></button>
        <h1>{{ page.title }}</h1>
        <select v-if="scoped && devices?.length" v-model="selected" aria-label="选择设备">
          <option v-for="item in devices" :key="item.deviceId" :value="item.deviceId">{{ item.name }} · {{ item.deviceId }}</option>
        </select>
        <button class="round" aria-label="立即刷新" title="立即刷新" @click="refresh++"><Icon :key="refresh" name="refresh" /></button>
        <button class="round" :aria-label="dark ? '切换浅色' : '切换深色'" @click="$emit('toggle')">
          <Icon :name="dark ? 'sun' : 'moon'" />
        </button>
      </header>
      <AuditPanel v-if="page.id === 'audit'" />
      <DeviceManager v-else-if="page.id === 'devices'" :devices="devices ?? []" :state :admin="session.admin"
        @changed="id => { if (id) selected = id; refresh++ }" />
      <Result v-else :state :empty="!selectedDevice && '还没有设备，请等待首次上报或由管理员添加设备'">
        <template v-if="selectedDevice">
          <div class="device-info">
            <span :class="{ online: readingState(selectedDevice) === '设备在线' }"><i></i>{{ readingState(selectedDevice) }}</span>
            <span v-if="selectedDevice.recordedAt">最近采集 {{ selectedDevice.recordedAt }}</span>
            <span v-else>暂无采集数据</span>
          </div>
          <div :key="selected" class="stack">
            <Dashboard v-if="page.id === 'dashboard'" :item="selectedDevice" :dark  />
            <AlertPanel v-if="page.id === 'alerts'" :id="selected" :admin="session.admin" />
            <AnomalyPanel v-if="page.id === 'anomalies'" :id="selected" />
            <RecentTable v-if="page.id === 'records'" :id="selected" />
            <QaPanel v-if="page.id === 'qa'" :id="selected" />
          </div>
        </template>
      </Result>
    </main>
  </div>
</template>
