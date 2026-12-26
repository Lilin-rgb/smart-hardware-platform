<script setup lang="ts">
import type { LoadState } from '@/data'
defineProps<{ state: LoadState; empty?: string | false }>()
</script>

<template>
  <div v-if="state.loading || state.error || empty" class="message" :class="{ error: state.error }" role="status">
    {{ state.loading ? '正在加载…' : state.error || empty }}
  </div>
  <slot v-else />
</template>
