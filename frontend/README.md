# plugin-dn 前端（龙之谷 Wujie 子应用）

Vue 3 + TypeScript + Vite + Element Plus，作为 Wujie 微前端子应用嵌入 GamePlatform 宿主。
API 契约见 `game_platform_manger/.scratch/plugin-research-2026-12/10-dn-api-contract.md`（§1–§9 路径、§11 响应形状、§11.1 密码语义、§11.2 错误码）。

## 开发与构建

```powershell
cd plugin-dn\frontend
npm install
npm run dev        # http://localhost:3105 ，/api 代理到 http://localhost:8080
npm run build      # 产物输出到 ..\plugin-dn-core\src\main\resources\ui（emptyOutDir）
npm run typecheck  # vue-tsc --noEmit
npm run smoke      # 构建产物冷启动逐路由渲染冒烟（7 个契约路由）
```

开发模式未挂载 Wujie 时，用 `http://localhost:3105/#/dashboard?instanceId=1` 指定实例。

## 路由（与 DnExtension.getMenus() 严格对齐）

| order | path | 页面 | 标题 |
|---|---|---|---|
| 1 | `/dashboard` | DnDashboard.vue | 概览 |
| 10 | `/accounts` | DnAccounts.vue | 账号管理 |
| 20 | `/characters` | DnCharacters.vue | 角色管理 |
| 30 | `/mail` | DnMail.vue | 邮件发放 |
| 40 | `/cash` | DnCash.vue | 点券管理 |
| 50 | `/restraints` | DnRestraints.vue | 封禁管理 |
| 60 | `/logs` | DnLogs.vue | 日志查询 |

另有 `/` → `/dashboard` 重定向与 `/:pathMatch(.*)*` → DnNotFound.vue。全部使用 hash 路由。

## 关键约定

- 所有接口集中在 `src/api/dn.ts`，统一为 `/api/plugin/dn/instances/{instanceId}/...`；`src/api/request.ts` 解包 `Result<T>`，**只按 `Result.code` 判断成功**（200/0），业务错误（1xxxx / 50101）抛 `ApiError`，`formatDnError()` 统一转成带错误码的中文文案。
- 高危写操作（注册、重置密码、发邮件、设置点券、新增/解除封禁、解锁账号）全部经 `ElMessageBox.confirm` 二次确认。
- 注册 / 改密传 **6~18 位明文密码**，由存储过程内部做 MD5；前端绝不预哈希（§11.1）。
- 连接档案仅支持 `direct` 直连，不提供 `tunnel` 选项（后端返回 10011）；密码不回传，留空保存 = 保留旧值。
- 在线列表 / 踢下线恒返回 50101（调研 R1 待实测）：相关按钮禁用并用 tooltip 说明「待实测确认（调研 R1）」。
- 封禁时长 `duration` 单位为**天**：留空 = 默认 7 天，`0` = 永久（2079-06-06）。
- 日志仅支持 `type=common`（表 `DNServerLog.dbo.CommonLogs<YYYYMMDD>`），日期格式 `YYYYMMDD`，缺省今天。
- 点券设置是**绝对值**（`P_ModCashBalance`），查询余额对不存在账号返回 10606 而非 0。
- Night Ops token 副本位于 `src/styles/variables.scss`（Wujie shadow DOM 不继承宿主 CSS 变量）；`vite.config.ts` 通过 `css.preprocessorOptions.scss.additionalData` 注入。

## 目录

```
src/
  api/request.ts       fetch + Result 信封解包 + token 注入 + ApiError
  api/dn.ts            全部 DN 接口、类型、错误码说明、响应归一化
  components/DnPageHeader.vue
  composables/useInstance.ts   instanceId 解析（Wujie store 优先，dev 用 ?instanceId=）
  pages/Dn*.vue        7 个业务页 + DnNotFound
  router/index.ts      hash 路由 + 初始导航兜底
  stores/plugin.ts     Pinia：Wujie props 同步（GAME_CODE='dn'）
  styles/              Night Ops 变量与全局样式
  utils/               runtime / pluginSDK / wujiePopperFix / types
scripts/smoke-render.mjs  构建产物渲染冒烟
```
