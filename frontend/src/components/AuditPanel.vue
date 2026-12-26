<script setup lang="ts">
import { api } from '@/api/telemetry'
import { useData } from '@/data'
import Result from './Result.vue'
const { data: items, state } = useData(api.audit)
</script>

<template>
  <section class="card">
    <h2>最近操作</h2>
    <Result :state :empty="!items?.length && '暂无操作日志'">
      <article v-for="(item, index) in items" :key="index">
        <div>
          <h3>{{ item.actor }} · {{ item.actionName }}
            <small :class="{ error: item.resultCode >= 400 }">{{ item.resultCode >= 400 ? '失败' : '成功' }}（{{ item.resultCode }}）</small>
          </h3>
          <p>{{ item.resourcePath }}</p>
        </div>
        <small>{{ item.performedAt }}</small>
      </article>
    </Result>
  </section>
</template>
