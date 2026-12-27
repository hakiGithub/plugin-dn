/**
 * 构建产物渲染冒烟测试（龙之谷 7 个契约路由）。
 *
 * 用 global-jsdom 安装 jsdom 到 globalThis，以真实 ES 模块方式 import 产物入口，
 * 让路由懒加载的相对路径 chunk 正常解析，验证每个契约路由都能渲染出页面内容。
 *
 * URL 带 ?instanceId=1，使会自动加载数据的页面（dashboard / accounts / characters / logs）
 * 真实走一遍 API 层；fetch 桩返回 {code:200,data:null}，同时验证各响应归一化对空数据的容错。
 *
 * 关键设计：**每个路由起一个独立 Node 子进程**（jsdom 的 hash-history 不支持运行期导航，
 * 且同进程反复覆盖 globalThis 会让 Vue / vue-router 模块单例串味）。
 *
 * 用法：
 *   node scripts/smoke-render.mjs          # 跑全部 7 个路由
 *   node scripts/smoke-render.mjs --once /logs   # 只跑某个路由（内部使用）
 */
import { readFileSync, readdirSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)

const here = dirname(fileURLToPath(import.meta.url))
const uiDir = join(here, '..', '..', 'plugin-dn-core', 'src', 'main', 'resources', 'ui')
const assetsDir = join(uiDir, 'assets')

/** 契约 §2.4：path -> 页面上必须出现的标志文本 */
const CONTRACT_ROUTES = [
  ['/dashboard', ['概览', '连接状态', '账号数', '角色数', '能力可用性', '待实测']],
  ['/accounts', ['账号管理', '连接档案', '测试连接', '账号列表', '注册账号']],
  ['/characters', ['角色管理', '按账号查询', '按角色名搜索', '角色详情', '查询']],
  ['/mail', ['邮件发放', '接收角色 ID', '金币', '物品附件', '发送邮件']],
  ['/cash', ['点券管理', '当前余额', '查询余额', '设置点券']],
  ['/restraints', ['封禁管理', '封禁列表', '新增封禁', '解锁账号', '解除封禁']],
  ['/logs', ['日志查询', '日志日期', '关键字', 'type = common', '仅支持通用日志', '搜索']]
]

const QUERY = '?instanceId=1'

async function renderOnce(path) {
  const globalJsdom = (await import('global-jsdom')).default
  const html = readFileSync(join(uiDir, 'index.html'), 'utf8')
  const mainJs = readdirSync(assetsDir).find((f) => /^index-.*\.js$/.test(f))
  if (!mainJs) throw new Error('未找到入口 JS，请先 npm run build')

  const cleanup = globalJsdom(html, { url: `http://localhost/#${path}${QUERY}` })

  const captured = []
  const origError = console.error
  console.error = (...args) => captured.push(args.map(String).join(' '))

  const stubFetch = async () => ({
    ok: true,
    status: 200,
    json: async () => ({ code: 200, message: 'ok', data: null }),
    text: async () => ''
  })
  Object.defineProperty(globalThis, 'fetch', { value: stubFetch, configurable: true, writable: true })
  Object.defineProperty(window, 'fetch', { value: stubFetch, configurable: true, writable: true })

  const RO = class {
    observe() {}
    unobserve() {}
    disconnect() {}
  }
  globalThis.ResizeObserver = RO
  window.ResizeObserver = RO
  globalThis.IntersectionObserver = RO
  window.IntersectionObserver = RO
  window.scrollTo = () => {}
  if (!window.Element.prototype.scrollTo) window.Element.prototype.scrollTo = () => {}

  await import(pathToFileURL(join(assetsDir, mainJs)).href)

  let text = ''
  let len = 0
  for (let i = 0; i < 80; i += 1) {
    await new Promise((r) => setTimeout(r, 50))
    const app = document.getElementById('app')
    text = app?.textContent ?? ''
    len = app?.innerHTML.length ?? 0
    // 应用外壳（config-provider + 空 router-view）很短；超过 200 字符说明懒加载页面已渲染出来
    if (len > 200) break
  }

  console.error = origError
  const hash = window.location.hash
  cleanup()
  return {
    text,
    len,
    hash,
    errors: captured.filter((e) => !/Not implemented|Could not parse CSS/.test(e))
  }
}

// ---- 子进程模式：只渲染一个路由并打印 JSON ----
if (process.argv[2] === '--once') {
  const path = process.argv[3] || '/dashboard'
  try {
    const r = await renderOnce(path)
    process.stdout.write('@@RESULT@@' + JSON.stringify(r))
  } catch (e) {
    process.stdout.write('@@RESULT@@' + JSON.stringify({ text: '', len: 0, hash: '', errors: [String(e.message)] }))
  }
  process.exit(0)
}

// ---- 主模式：逐路由起子进程 ----
console.log('=== 龙之谷（dn）构建产物渲染冒烟测试（契约 §2.4 七项路由）===\n')
let failed = false
for (const [path, markers] of CONTRACT_ROUTES) {
  let r
  try {
    const { stdout } = await execFileAsync(process.execPath, [fileURLToPath(import.meta.url), '--once', path], {
      cwd: join(here, '..'),
      timeout: 60000
    })
    const idx = stdout.indexOf('@@RESULT@@')
    r = JSON.parse(stdout.slice(idx + '@@RESULT@@'.length))
  } catch (e) {
    r = { text: '', len: 0, hash: '', errors: [`子进程失败: ${e.message}`] }
  }
  const missing = markers.filter((m) => !(r.text || '').includes(m))
  const expectedHash = `#${path}${QUERY}`
  const hashOk = r.hash === expectedHash
  const ok = missing.length === 0 && r.len > 200 && hashOk
  if (!ok) failed = true
  console.log(
    `${ok ? 'OK  ' : 'FAIL'} ${path.padEnd(12)} 渲染 ${String(r.len).padStart(6)} 字符  hash=${String(r.hash).padEnd(28)}` +
      (missing.length ? ` 缺失:[${missing.join(',')}]` : '') +
      (hashOk ? '' : ` hash不符(期望 ${expectedHash})`) +
      (r.errors?.length ? `  错误:${r.errors[0].slice(0, 90)}` : '')
  )
}
console.log(`\n结果: ${failed ? 'FAIL' : 'PASS'}`)
process.exit(failed ? 1 : 0)
