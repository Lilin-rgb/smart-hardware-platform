<script setup lang="ts">
import { ref } from 'vue'
import { api, type DeviceLatest, type Limits } from '@/api/telemetry'
import { readingState, type LoadState } from '@/data'
import Icon from './Icon.vue'
import Result from './Result.vue'

defineProps<{ devices: DeviceLatest[]; state: LoadState; admin: boolean }>()
const emit = defineEmits<{ changed: [id?: string] }>()
const dialog = ref<HTMLDialogElement>()
const titles = { add: '添加设备', edit: '编辑设备', limits: '告警阈值', remove: '删除设备' }
const mode = ref<keyof typeof titles>('limits')
const device = ref({ deviceId: '', name: '', location: '' })
const limits = ref<Limits>()
const custom = ref(false)
const busy = ref(false)
const error = ref('')

async function open(action: keyof typeof titles, item?: DeviceLatest) {
  mode.value = action
  device.value = { deviceId: item?.deviceId ?? '', name: item?.name ?? '', location: item?.location ?? '' }
  limits.value = undefined
  error.value = ''
  dialog.value?.showModal()
  if (action !== 'limits') return
  busy.value = true
  try {
    const result = await api.thresholds(device.value.deviceId)
    limits.value = result.limits
    custom.value = result.custom
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}

async function save(reset = false) {
  const { deviceId, name, location } = device.value
  busy.value = true
  error.value = ''
  try {
    switch (mode.value) {
      case 'add': await api.create(device.value); break
      case 'edit': await api.update(deviceId, { name, location }); break
      case 'remove': await api.remove(deviceId); break
      case 'limits': await api.saveLimits(deviceId, reset ? undefined : limits.value); break
    }
    dialog.value?.close()
    emit('changed', mode.value === 'add' ? deviceId : undefined)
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
      <h2>设备列表</h2>
      <button v-if="admin" class="primary" @click="open('add')"><Icon name="plus" />添加设备</button>
    </div>
    <Result :state :empty="!devices.length && '还没有登记设备'">
      <article v-for="item in devices" :key="item.deviceId">
        <div>
          <h3>{{ item.name }} <small>{{ item.deviceId }} · {{ readingState(item) }}</small></h3>
          <p>{{ item.location || '未设置位置' }} · {{ item.lastSeen ? '最后上报 ' + item.lastSeen : '尚未上报' }}</p>
        </div>
        <div class="actions">
          <button @click="open('limits', item)">告警阈值</button>
          <template v-if="admin">
            <button @click="open('edit', item)">编辑</button>
            <button class="error" @click="open('remove', item)">删除</button>
          </template>
        </div>
      </article>
    </Result>
  </section>
  <dialog ref="dialog" class="card" aria-labelledby="dialog-title" @cancel="busy && $event.preventDefault()">
    <form @submit.prevent="admin && !busy && save()">
      <div class="row">
        <h2 id="dialog-title">{{ titles[mode] }}</h2>
        <button type="button" :disabled="busy" aria-label="关闭" @click="dialog?.close()"><Icon name="close" /></button>
      </div>
      <template v-if="mode === 'remove'">
        <p>确认删除 {{ device.name }}（{{ device.deviceId }}）？此操作无法撤销。</p>
      </template>
      <template v-else-if="mode === 'limits'">
        <p>{{ device.deviceId }} · {{ limits ? (custom ? '自定义阈值' : '系统默认阈值') : busy ? '正在加载…' : '读取失败' }}</p>
        <div v-if="limits" class="pair">
          <label>温度下限（℃）<input v-model.number="limits.tempMin" :readonly="!admin" required type="number" min="-40" max="80" step="0.01" /></label>
          <label>温度上限（℃）<input v-model.number="limits.tempMax" :readonly="!admin" required type="number" min="-40" max="80" step="0.01" /></label>
          <label>湿度下限（%）<input v-model.number="limits.humMin" :readonly="!admin" required type="number" min="0" max="100" step="0.01" /></label>
          <label>湿度上限（%）<input v-model.number="limits.humMax" :readonly="!admin" required type="number" min="0" max="100" step="0.01" /></label>
        </div>
      </template>
      <template v-else>
        <label>设备编号<input v-model.trim="device.deviceId" :readonly="mode === 'edit'" required maxlength="64" /></label>
        <label>设备名称<input v-model.trim="device.name" required maxlength="128" /></label>
        <label>部署位置<input v-model.trim="device.location" maxlength="128" /></label>
      </template>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div v-if="admin && (mode !== 'limits' || limits)" class="actions">
        <button v-if="mode === 'limits' && custom" type="button" :disabled="busy" @click="save(true)">恢复默认</button>
        <button type="button" :disabled="busy" @click="dialog?.close()">取消</button>
        <button class="primary" :disabled="busy">{{ busy ? '提交中…' : mode === 'remove' ? '确认删除' : '保存' }}</button>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
dialog { width: min(420px, 92%); background: var(--solid); color: inherit; }
dialog::backdrop { background: #050e2655; backdrop-filter: blur(5px); }
form { display: grid; gap: 16px; }
.pair { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.actions { justify-content: end; }
</style>
