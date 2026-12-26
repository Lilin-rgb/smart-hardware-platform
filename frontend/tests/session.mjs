import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { setImmediate } from 'node:timers/promises'
import { createRenderer } from 'vue'
import { build } from 'vite'
import vue from '@vitejs/plugin-vue'
import { resolve } from 'node:path'

// 直接运行客户端组件，使用内存宿主测试权限和过期行为，无需数据库、浏览器或监听端口。
const bundled = await build({
  configFile: false, logLevel: 'error',
  plugins: [vue()],
  resolve: { alias: { '@': resolve('src') } },
  build: {
    lib: { entry: 'src/App.vue', formats: ['es'] },
    minify: false, write: false,
    rollupOptions: {
      external: id => id === 'vue' || id.endsWith('/HistoryChart.vue'),
      output: { inlineDynamicImports: true, paths: { vue: import.meta.resolve('vue') } }
    }
  }
})
const code = bundled[0].output[0].code
const { default: App } = await import('data:text/javascript;base64,' + Buffer.from(code).toString('base64'))

function element(type, text = '') {
  return {
    type, text, children: [], listeners: {}, attrs: {},
    get options() { return this.children.filter(el => el.type === 'option') },
    addEventListener(key, handler) { this.listeners[key] = handler }
  }
}
const remove = child => {
  const siblings = child.parent?.children
  if (siblings?.includes(child)) siblings.splice(siblings.indexOf(child), 1)
}
const { createApp } = createRenderer({
  createElement: type => element(type),
  createText: text => element('text', text),
  createComment: () => element('comment'),
  insert(child, parent, anchor) {
    remove(child)
    const index = anchor ? parent.children.indexOf(anchor) : parent.children.length
    parent.children.splice(index, 0, child)
    child.parent = parent
  },
  remove,
  patchProp(el, key, _, val) { el.attrs[key] = val },
  setText(el, text) { el.text = text },
  setElementText(el, text) { el.text = text; el.children = [] },
  parentNode: el => el.parent,
  nextSibling: el => el.parent.children[el.parent.children.indexOf(el) + 1]
})
const nodes = el => [el, ...el.children.flatMap(nodes)]
const content = el => nodes(el).map(n => n.text).join('')

globalThis.localStorage = { getItem() { return 'light' }, setItem() {} }
globalThis.document = Object.assign(new EventTarget(), { documentElement: { classList: { toggle() {} } } })
globalThis.location = { hash: '#devices' }
globalThis.window = Object.assign(new EventTarget(), { setTimeout, setInterval, scrollTo() {} })

for (const admin of [true, false]) {
  const account = { user: admin ? 'admin' : 'viewer', admin }
  let expired = false
  const calls = []
  globalThis.fetch = async (url, options) => {
    calls.push([url, options])
    if (expired) return new Response(null, { status: 401 })
    const data = ['/api/login', '/api/session'].includes(url) ? account : url === '/api/devices/latest' ? [] : {}
    return Response.json({ code: 0, data })
  }
  const host = element('root')
  const app = createApp(App)
  app.mount(host)
  await setImmediate()
  assert.equal(content(host).includes('操作日志'), admin)
  assert.equal(content(host).includes('添加设备'), admin)
  assert.match(content(host), /还没有登记设备/)
  expired = true
  nodes(host).find(el => el.attrs.title === '立即刷新').attrs.onClick()
  await setImmediate()
  assert.equal(location.hash, 'login')
  assert.match(content(host), /登录已过期/)
  assert.doesNotMatch(content(host), /操作日志|设备列表/)
  const [username, password] = nodes(host).filter(el => el.type === 'input')
  username.listeners.input({ target: { value: account.user } })
  password.listeners.input({ target: { value: randomUUID() } })
  nodes(host).find(el => el.type === 'form').attrs.onSubmit({ preventDefault() {} })
  await setImmediate()
  const [url, options] = calls.at(-1)
  assert.equal(url, '/api/login')
  assert.equal(options.headers['X-Requested-With'], 'XMLHttpRequest')
  assert.match(content(host), /账号或密码不正确/)
  expired = false
  password.listeners.input({ target: { value: randomUUID() } })
  nodes(host).find(el => el.type === 'form').attrs.onSubmit({ preventDefault() {} })
  await setImmediate()
  assert.match(content(host), /监控概览/)
  assert.equal(content(host).includes('操作日志'), admin)
  let device = { deviceId: 'A', status: 'offline', temperature: null, humidity: null, recordedAt: null }
  globalThis.fetch = async url => {
    if (url === '/api/devices/latest') return Response.json({ code: 0, data: [device] })
    if (url.startsWith('/api/stats?')) return Response.json({ code: 1, msg: '统计读取失败' }, { status: 500 })
    return Response.json({ code: 0, data: [] })
  }
  const refresh = nodes(host).find(el => el.attrs.title === '立即刷新').attrs.onClick
  refresh()
  await setImmediate()
  assert.match(content(host), /设备离线/)
  assert.match(content(host), /统计读取失败/)
  assert.match(content(host), /所选时段暂无采集数据/)
  device = { ...device, status: 'online', stale: true, recordedAt: '2026-01-01 00:00:00' }
  refresh()
  await setImmediate()
  assert.match(content(host), /数据过期/)
  assert.doesNotMatch(content(host), /设备在线/)
  app.unmount()
  location.hash = '#devices'
}
console.log('管理员、只读用户、登录失效、登录失败、看板空态与错误、设备离线与数据过期检查通过')
