<script setup lang="ts">
const paths = {
  wave: 'M2 12h3l3-8 5 16 3-11 2 3h4',
  grid: 'M4 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Zm11 0h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1ZM4 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-5a1 1 0 0 1 1-1Zm11 0h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1v-5a1 1 0 0 1 1-1Z',
  bell: 'M5.5 10a6.5 6.5 0 0 1 13 0c0 5 2 5 2 7H3.5c0-2 2-2 2-7ZM10 20q2 3 4 0',
  chip: 'M6 4h12q2 0 2 2v12q0 2-2 2H6q-2 0-2-2V6q0-2 2-2M9 9h6v6H9ZM8 2v2m8-2v2M8 20v2m8-2v2M2 8h2m-2 8h2M20 8h2m-2 8h2',
  history: 'M3 10a9 9 0 1 1 1 7M3 5v5h5m4-3v6l3 2',
  chat: 'M9 20H7l-4 2V8q0-5 5-5h8q5 0 5 5v7q0 5-5 5H9ZM7 9h10M7 14h6',
  log: 'M6 2h9l5 5v13q0 2-2 2H6q-2 0-2-2V4q0-2 2-2ZM14 2v6h6M8 12h8m-8 4h6',
  user: 'M8 8a4 4 0 1 0 8 0 4 4 0 1 0-8 0ZM4 21a8 6 0 1 1 16 0',
  lock: 'M7 10V7a5 5 0 1 1 10 0v3M6 10h12q2 0 2 2v7q0 2-2 2H6q-2 0-2-2v-7q0-2 2-2ZM12 14v3',
  exit: 'M10 3H5q-2 0-2 2v14q0 2 2 2h5m-1-9h12m-5-5 5 5-5 5',
  moon: 'M21 14A9.5 9.5 0 0 1 10 3a9.5 9.5 0 1 0 11 11Z',
  sun: 'M7 12a5 5 0 1 0 10 0 5 5 0 1 0-10 0ZM12 1v2m0 18v2M1 12h2m18 0h2M4 4l1.5 1.5M18.5 18.5 20 20M4 20l1.5-1.5M18.5 5.5 20 4',
  refresh: 'M20 10A8.5 8.5 0 1 0 20 16M20 4v6h-6',
  menu: 'M3 5h18M3 12h18M3 19h18',
  close: 'M5 5l14 14M19 5 5 19',
  next: 'M9 5l7 7-7 7',
  plus: 'M4 12h16M12 4v16',
  download: 'M12 2v14m-5-5 5 5 5-5M4 16v4q0 1 1 1h14q1 0 1-1v-4',
  temperature: 'M9 5a3 3 0 0 1 6 0v8a5 5 0 1 1-6 0ZM12 10v7m-1 0a1 1 0 1 0 2 0 1 1 0 1 0-2 0ZM18 5h2m-2 4h2',
  humidity: 'M12 2Q4.5 11 4.5 14a7.5 7.5 0 1 0 15 0Q19.5 11 12 2ZM8 14q0 3 3 4',
}
defineProps<{ name: keyof typeof paths }>()
</script>

<template>
  <svg class="icon" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path :d="paths[name]" />
  </svg>
</template>
