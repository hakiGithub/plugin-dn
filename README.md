# plugin-dn — 龙之谷（Dragon Nest）管理插件

GamePlatform 的龙之谷插件：通过 **MSSQL 存储过程** 管理账号、角色、邮件、点券、封禁与日志。

- `plugin.id`：`plugin-dn`
- `gameCode`：`dn`
- 部署方式：`docker-compose`（编排模板由 `deploy/DnDeployConfig` 声明）

## 通信路线

**直连 MSSQL（SQL Server）存储过程**，不是 RCON、不是 HTTP API。

| 项 | 值 |
|---|---|
| 容器内网地址 | `db:1433`（默认） |
| 宿主机映射 | `127.0.0.1:33579`（Wine 栈）/ `33578`（原始 VM，二者不同） |
| 登录用户 | `DragonNest` |
| 默认库 | `DNMembership` |
| 库清单 | `DNMembership` / `DNWorld` / `DNGSM` / `DNStaging` / `DNServerLog` |

> ⚠️ 插件跑在宿主侧还是容器侧，决定 `dbHost/dbPort` 怎么填：宿主机连 `127.0.0.1:33579`，
> 同 compose 网络内连 `db:1433`。填错会连不上。

### SQL 红线

- **只用存储过程改数据**，禁止直接 `INSERT/UPDATE/DELETE` 业务表。
- 所有 SQL **参数化**（`?` 占位）；动态表名（日志按日表）经白名单 + 日期格式校验。
- 密码：`__NX__CreateAccount` / `__NX__ModPassword` 接收 **6~18 位明文**，过程内部算大写 MD5。
  **不要预哈希**（会双重哈希，玩家永远登录不上）。`DnSqlSupport.md5Upper` 仅用于校验/比对。
- SSH 隧道（`tunnelMode=tunnel`）**未实现**，保存时显式拒绝（`code=10011`），不会悄悄按直连处理。

## 已实现能力

| 页面 | 能力 |
|---|---|
| 概览 `/dashboard` | 连接状态、账号/角色数、能力探测结果（`capabilities`） |
| 账号管理 `/accounts` | 连接档案、分页列表、注册、重置密码、解锁 |
| 角色管理 `/characters` | 按账号/名字查角色、角色详情 |
| 邮件发放 `/mail` | 金币 + 最多 5 组物品（`P_SendDOLISMail`） |
| 点券管理 `/cash` | 查余额（OUTPUT 参数）、设点券（绝对值） |
| 封禁管理 `/restraints` | 列表、新增（账号/角色 × 登录/聊天/交易）、解除 |
| 日志查询 `/logs` | 仅 `type=common`，按日表 `CommonLogs<YYYYMMDD>` |

## 已知边界

- **在线列表 / 踢下线：未实现**，Controller 恒返回 `code=50101`（"通道待实测确认"）。
  过程名存在但**参数签名未导出**，不臆测调用参数。
- `type=common` 之外的日志类型（ping / speedhack）未开放。
- `DNGSM.dbo.RestraintReasons` 为空，封禁原因 ID 固定传 0；原因文本写 `@nvcMemo` / `@nvcRestraintMessage`。
- 角色列表分页在内存中完成（过程无分页参数）。
- **未做真实 SQL Server 端到端联调**：`P_SendDOLISMail` 的 74 个参数、OUTPUT 参数、
  `sys.objects` 探测、`P_AddRestraint` 写入均只经过程定义核对 + 单元测试，**上线前需实库冒烟**。

## 构建与测试

```powershell
# 需先安装平台 SDK（一次性）：
#   mvn -f game_platform_manger/backend/sdk/pom.xml install -DskipTests
mvn -B -o -f plugin-dn/pom.xml test          # 74 UT
mvn -B -o -f plugin-dn/pom.xml -DskipTests package
```

## 相关文档

- 调研：`game_platform_manger/.scratch/plugin-research-2026-12/02-dragon-nest.md`
- API 契约：`game_platform_manger/.scratch/plugin-research-2026-12/10-dn-api-contract.md`
- 扩展 SOP：`game_platform_manger/.scratch/plugin-research-2026-12/07-dn-and-expansion-sop.md`
