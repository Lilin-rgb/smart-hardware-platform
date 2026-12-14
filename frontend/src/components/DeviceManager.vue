<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  createDevice,
  deleteDevice,
  updateDevice,
  type DeviceItem
} from '@/api/telemetry'

const props = defineProps<{
  devices: DeviceItem[]
  selectedDeviceId: string
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'select-device', deviceId: string): void
  (e: 'mutated'): void
}>()

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const submitting = ref(false)
const deletingId = ref<string | null>(null)
const operationError = ref<string | null>(null)

const form = reactive({
  deviceId: '',
  name: '',
  location: ''
})

function openCreateDialog() {
  operationError.value = null
  dialogMode.value = 'create'
  form.deviceId = ''
  form.name = ''
  form.location = ''
  dialogVisible.value = true
}

function openEditDialog(row: DeviceItem) {
  operationError.value = null
  dialogMode.value = 'edit'
  form.deviceId = row.deviceId
  form.name = row.name
  form.location = row.location
  dialogVisible.value = true
}

async function handleSubmit() {
  const deviceId = form.deviceId.trim()
  const name = form.name.trim()
  const location = form.location.trim()

  if (dialogMode.value === 'create' && !deviceId) {
    ElMessage.warning('请填写设备编号（deviceId）')
    return
  }
  if (!name) {
    ElMessage.warning('请填写设备名称')
    return
  }

  submitting.value = true
  operationError.value = null
  try {
    if (dialogMode.value === 'create') {
      await createDevice({ deviceId, name, location })
      ElMessage.success(`设备 ${deviceId} 创建成功`)
    } else {
      await updateDevice(deviceId, { name, location })
      ElMessage.success(`设备 ${deviceId} 更新成功`)
    }
    dialogVisible.value = false
    emit('mutated')
  } catch (err: unknown) {
    // 原样展示后端返回的业务错误信息（如重复 deviceId）
    const msg = err instanceof Error ? err.message : '操作失败'
    operationError.value = msg
    ElMessage.error(msg)
  } finally {
    submitting.value = false
  }
}

async function handleDelete(row: DeviceItem) {
  deletingId.value = row.deviceId
  operationError.value = null
  try {
    await deleteDevice(row.deviceId)
    ElMessage.success(`设备 ${row.deviceId} 已删除`)
    emit('mutated')
  } catch (err: unknown) {
    // 删除有历史数据时，把后端返回的受保护错误原样展示给用户
    const msg = err instanceof Error ? err.message : '删除设备失败'
    operationError.value = msg
    ElMessage.error(msg)
  } finally {
    deletingId.value = null
  }
}
</script>

<template>
  <section id="devices-section" class="panel-card device-card">
    <div class="section-header">
      <div>
        <h2 class="section-title">设备管理</h2>
        <p class="section-sub tabular-nums">
          共登记 {{ props.devices.length }} 台设备，在线
          {{ props.devices.filter((d) => d.status === 'online').length }} 台（存在历史遥测数据时禁止删除）
        </p>
      </div>

      <el-button type="primary" size="default" @click="openCreateDialog">
        新增设备
      </el-button>
    </div>

    <el-alert
      v-if="operationError"
      :title="operationError"
      type="error"
      show-icon
      closable
      @close="operationError = null"
    />

    <el-table
      :data="props.devices"
      v-loading="props.loading && props.devices.length === 0"
      stripe
      size="small"
      style="width: 100%"
      empty-text="暂无已登记设备"
    >
      <el-table-column prop="deviceId" label="设备编号" width="140">
        <template #default="{ row }">
          <button
            type="button"
            class="device-link"
            :class="{ active: row.deviceId === props.selectedDeviceId }"
            @click="emit('select-device', row.deviceId)"
          >
            {{ row.deviceId }}
          </button>
        </template>
      </el-table-column>

      <el-table-column prop="name" label="设备名称" min-width="170">
        <template #default="{ row }">
          <span class="name-text">{{ row.name || '--' }}</span>
        </template>
      </el-table-column>

      <el-table-column prop="location" label="部署位置" min-width="160">
        <template #default="{ row }">
          <span class="muted-text">{{ row.location || '未配置位置' }}</span>
        </template>
      </el-table-column>

      <el-table-column prop="status" label="在线状态" width="110">
        <template #default="{ row }">
          <span class="status-cell" :class="row.status === 'online' ? 'is-online' : 'is-offline'">
            <span class="pulse-dot" :class="row.status === 'online' ? 'online' : 'offline'" />
            <span>{{ row.status === 'online' ? '在线' : '离线' }}</span>
          </span>
        </template>
      </el-table-column>

      <el-table-column prop="lastSeen" label="上次上报时间" width="175">
        <template #default="{ row }">
          <span class="tabular-nums muted-text">{{ row.lastSeen || '从未上报' }}</span>
        </template>
      </el-table-column>

      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <div class="action-group">
            <el-button type="primary" link size="small" @click="openEditDialog(row)">
              编辑
            </el-button>
            <el-popconfirm
              :title="`确认删除设备 ${row.deviceId} 吗？`"
              confirm-button-text="确认删除"
              cancel-button-text="取消"
              confirm-button-type="danger"
              @confirm="handleDelete(row)"
            >
              <template #reference>
                <el-button
                  type="danger"
                  link
                  size="small"
                  :loading="deletingId === row.deviceId"
                >
                  删除
                </el-button>
              </template>
            </el-popconfirm>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新增硬件设备' : `编辑设备：${form.deviceId}`"
      width="440px"
      destroy-on-close
    >
      <el-form label-position="top" @submit.prevent="handleSubmit">
        <el-form-item label="设备编号（deviceId）" required>
          <el-input
            v-model="form.deviceId"
            :disabled="dialogMode === 'edit'"
            placeholder="例如 DEV-002 或 STM32-LAB-01"
            maxlength="64"
          />
        </el-form-item>
        <el-form-item label="设备名称" required>
          <el-input
            v-model="form.name"
            placeholder="例如 实验室温湿度节点 02"
            maxlength="128"
          />
        </el-form-item>
        <el-form-item label="部署位置">
          <el-input
            v-model="form.location"
            placeholder="例如 实验楼 302 靠窗工位"
            maxlength="128"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <div class="dialog-footer">
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">
            {{ dialogMode === 'create' ? '确认新增' : '保存修改' }}
          </el-button>
        </div>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.device-card {
  position: relative;
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  scroll-margin-top: 78px;
  background: transparent;
  backdrop-filter: none;
  -webkit-backdrop-filter: none;
}

.device-card::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
  background: var(--bg-card);
  backdrop-filter: var(--glass-blur);
  -webkit-backdrop-filter: var(--glass-blur);
  z-index: -1;
  pointer-events: none;
  transition: background-color 0.22s var(--ease-apple);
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

.device-link {
  border: none;
  background: transparent;
  padding: 2px 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  cursor: pointer;
  transition: color 0.18s var(--ease-apple);
}

.device-link:hover,
.device-link.active {
  color: var(--brand-primary);
  text-decoration: underline;
  text-underline-offset: 3px;
}

.name-text {
  font-weight: 500;
  color: var(--text-primary);
}

.muted-text {
  color: var(--text-secondary);
}

.status-cell {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 13px;
  font-weight: 600;
}

.status-cell.is-online {
  color: var(--online-accent);
}

.status-cell.is-offline {
  color: var(--offline-accent);
}

.action-group {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
</style>
