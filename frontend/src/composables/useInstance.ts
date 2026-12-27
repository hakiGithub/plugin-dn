/**
 * 实例上下文与通用格式化工具
 */
import { ref, onMounted, onUnmounted, computed, unref, type Ref } from 'vue'
import { useRoute } from 'vue-router'
import { usePluginStore } from '@/stores/plugin'

/**
 * 解析当前实例 ID：Wujie store 优先，dev 模式回退 ?instanceId= 查询参数
 */
export function useInstanceId(): Ref<number | null> {
  const store = usePluginStore()
  const route = useRoute()

  return computed<number | null>(() => {
    if (store.instanceId !== null) {
      return store.instanceId
    }
    const fromQuery = Number(route.query.instanceId)
    return Number.isNaN(fromQuery) || fromQuery <= 0 ? null : fromQuery
  })
}

/**
 * 定时轮询：立即执行一次，组件卸载自动停止。
 * enabled 可以是 ref 也可以是 getter（供「仅当激活标签页时刷新」使用）。
 */
export function usePolling(
  fn: () => void | Promise<void>,
  intervalMs = 3000,
  enabled?: Ref<boolean> | (() => boolean)
) {
  const active = ref(false)
  let timer: ReturnType<typeof setInterval> | null = null

  const isEnabled = (): boolean => {
    if (enabled === undefined) return true
    return typeof enabled === 'function' ? enabled() : Boolean(unref(enabled))
  }

  function start(): void {
    if (timer) return
    active.value = true
    if (isEnabled()) void fn()
    timer = setInterval(() => {
      if (isEnabled()) void fn()
    }, intervalMs)
  }

  function stop(): void {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
    active.value = false
  }

  onMounted(start)
  onUnmounted(stop)

  return { start, stop, active }
}

/** 时间戳/日期时间字符串格式化 */
export function formatTime(ts?: number | string | null): string {
  if (ts === undefined || ts === null || ts === '') return '-'
  try {
    const d = new Date(ts)
    if (Number.isNaN(d.getTime())) return String(ts)
    return d.toLocaleString('zh-CN', { hour12: false })
  } catch {
    return String(ts)
  }
}

/** 统一错误信息提取 */
export function errMsg(e: unknown): string {
  if (e && typeof e === 'object' && 'message' in e) {
    return String((e as { message?: unknown }).message ?? '未知错误')
  }
  return String(e)
}
