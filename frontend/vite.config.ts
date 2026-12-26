import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig(({ mode }) => {
  // 只读取代理所需的环境变量，数据库等配置不进入浏览器。
  const env = loadEnv(mode, fileURLToPath(new URL('..', import.meta.url)), ['VITE_API_TARGET', 'SERVER_PORT'])
  const target = env.VITE_API_TARGET || { host: '127.0.0.1', port: Number(env.SERVER_PORT || 8080), protocol: 'http:' }
  return {
    plugins: [vue()],
    resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
    server: { host: '127.0.0.1', proxy: { '/api': { target, changeOrigin: true } } },
    build: {
      rollupOptions: {
        output: {
          manualChunks(id) {
            if (id.includes('/zrender/')) return 'renderer'
            if (id.includes('/echarts/')) return 'charts'
          }
        }
      }
    }
  }
})
