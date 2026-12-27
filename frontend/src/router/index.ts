import { createRouter, createWebHashHistory } from 'vue-router'
import type { RouteRecordRaw, Router } from 'vue-router'

/**
 * 路由表必须与后端 DnExtension.getMenus() 声明严格对齐（ADR-0001），
 * 否则点击菜单白屏。
 *
 * 冻结契约：共享契约 §2.4「龙之谷（dn）」七项，
 * order / path / title / icon 逐字一致，改动需先改契约再由 lead 统一通知。
 */
export const routes: RouteRecordRaw[] = [
  {
    path: '/',
    name: 'Root',
    redirect: '/dashboard'
  },
  // order 1
  {
    path: '/dashboard',
    name: 'DnDashboard',
    component: () => import('@/pages/DnDashboard.vue'),
    meta: { title: '概览', icon: 'Odometer', order: 1 }
  },
  // order 10
  {
    path: '/accounts',
    name: 'DnAccounts',
    component: () => import('@/pages/DnAccounts.vue'),
    meta: { title: '账号管理', icon: 'User', order: 10 }
  },
  // order 20
  {
    path: '/characters',
    name: 'DnCharacters',
    component: () => import('@/pages/DnCharacters.vue'),
    meta: { title: '角色管理', icon: 'Avatar', order: 20 }
  },
  // order 30
  {
    path: '/mail',
    name: 'DnMail',
    component: () => import('@/pages/DnMail.vue'),
    meta: { title: '邮件发放', icon: 'Message', order: 30 }
  },
  // order 40
  {
    path: '/cash',
    name: 'DnCash',
    component: () => import('@/pages/DnCash.vue'),
    meta: { title: '点券管理', icon: 'Coin', order: 40 }
  },
  // order 50
  {
    path: '/restraints',
    name: 'DnRestraints',
    component: () => import('@/pages/DnRestraints.vue'),
    meta: { title: '封禁管理', icon: 'Lock', order: 50 }
  },
  // order 60
  {
    path: '/logs',
    name: 'DnLogs',
    component: () => import('@/pages/DnLogs.vue'),
    meta: { title: '日志查询', icon: 'Document', order: 60 }
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'DnNotFound',
    component: () => import('@/pages/DnNotFound.vue'),
    meta: { title: '页面不存在' }
  }
]

/**
 * 契约 §2.4 菜单路径（供自检与测试引用，顺序即 order 顺序）
 */
export const CONTRACT_MENU_PATHS: readonly string[] = [
  '/dashboard',
  '/accounts',
  '/characters',
  '/mail',
  '/cash',
  '/restraints',
  '/logs'
] as const

/**
 * 创建路由实例
 *
 * 一律 hash 路由（Wujie 子应用挂着不同基址，history 模式会 404）。
 *
 * 注意：vue-router 依赖 history 自身发出的初始导航来填充 currentRoute。
 * 在 Wujie 沙箱 / jsdom 等环境里，hash history 的初始导航可能不触发，
 * 导致 currentRoute 停在 "/"（matched 为空）而首屏白屏。因此这里在创建后
 * 显式发起一次导航作为兜底，保证首屏一定有匹配到的路由。
 *
 * @param props Wujie 传入的 props；可能包含 route 指定初始路由
 */
export function createPluginRouter(props: Record<string, any> = {}): Router {
  const router = createRouter({
    history: createWebHashHistory(),
    routes,
    // 宿主外壳通常已有滚动容器；子应用内路由切换回到顶部
    scrollBehavior: () => ({ top: 0 })
  })

  // 初始导航兜底：props.route 优先，其次当前 hash，最后回落到 /dashboard
  const initialRoute = props?.route
  if (initialRoute && initialRoute !== '/') {
    void router.replace(initialRoute).catch(() => {})
  } else if (!router.currentRoute.value.matched.length) {
    const current = router.currentRoute.value.fullPath || '/'
    void router.replace(current).catch(() => {})
  }

  return router
}
