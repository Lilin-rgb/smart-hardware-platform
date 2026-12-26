import { inject, onScopeDispose, reactive, shallowRef, watch, type InjectionKey, type Ref } from 'vue'
import type { DeviceLatest } from './api/telemetry'

export const refreshKey: InjectionKey<Ref<number>> = Symbol()

export interface LoadState {
  loading: boolean
  error: string
}

// 轮询保留当前数据，切换筛选条件时立即清空。迟到的旧响应不能覆盖新的设备。
export function useData<T>(load: () => Promise<T>, filter = () => '', refresh = inject(refreshKey)) {
  const data = shallowRef<T>()
  const state = reactive({ loading: true, error: '' })
  let generation = 0
  let pending = false
  async function run(reset: boolean) {
    if (pending && !reset) return
    const token = ++generation
    pending = true
    if (reset) data.value = undefined
    state.loading = !data.value
    try {
      const result = await load()
      if (token === generation) {
        data.value = result
        state.error = ''
      }
    } catch (e) {
      if (token === generation) state.error = (e as Error).message
    } finally {
      if (token === generation) state.loading = pending = false
    }
  }
  watch(filter, () => run(true), { immediate: true })
  if (refresh) watch(refresh, () => run(false))
  onScopeDispose(() => generation++)
  return { data, state, reload: () => run(true) }
}

export function readingState(item: DeviceLatest) {
  if (item.status === 'offline') return '设备离线'
  if (!item.recordedAt) return '等待上报'
  return item.stale ? '数据过期' : '设备在线'
}

export function value(data: number | null | undefined, unit = '') {
  return data == null ? '—' : data.toFixed(1) + unit
}

export const alertLabels = { TRIGGERED: '待确认', ACKED: '已确认', RESOLVED: '已解决' }
export const methodLabels = { THREE_SIGMA: '固定 3σ', ISOLATION_FOREST: '孤立森林', BOTH: '双法命中' }
