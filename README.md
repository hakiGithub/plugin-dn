# plugin-dn

龙之谷（Dragon Nest）服务器管理插件，为 [Game Platform Manager](https://github.com/hakiGithub/game_platform_manager) 提供基于 MSSQL 存储过程的账号、角色、邮件、点券、封禁与日志管理。

## 基本信息

| 项 | 值 |
|---|---|
| `plugin.id` | `plugin-dn` |
| `gameCode` | `dn` |
| 插件版本 | `1.0.0` |
| 平台登记状态 | 开发中（存储过程逻辑经单元测试核对，尚未完成真实 SQL Server 端到端联调） |
| 通信路线 | **直连 SQL Server（MSSQL）存储过程**，不是 RCON、也不是 HTTP API |
| REST 前缀 | `/api/plugin/dn/` |
| Java 包名 | `com.gameplatform.plugin.dn` |
| 前端开发端口 | `3105`（`strictPort`） |

## 功能特性

### 管理菜单（7 项）

菜单由 `DnExtension.getMenus()` 声明：

| 菜单 | 路由 | 说明 |
|---|---|---|
| 概览 | `/dashboard` | 数据库连接状态、账号/角色数量统计、存储过程能力探测结果（`capabilities`） |
| 账号管理 | `/accounts` | 连接档案维护、账号分页列表、注册账号、重置密码、账号解锁 |
| 角色管理 | `/characters` | 按账号或角色名查询角色、查看角色详情 |
| 邮件发放 | `/mail` | 发送金币及最多 5 组物品附件（调用 `P_SendDOLISMail`） |
| 点券管理 | `/cash` | 查询点券余额（OUTPUT 参数）、设置点券（设为绝对值） |
| 封禁管理 | `/restraints` | 封禁列表、新增封禁（账号/角色 × 登录/聊天/交易）、解除封禁 |
| 日志查询 | `/logs` | 查询 `type=common` 通用日志，按日表 `CommonLogs<YYYYMMDD>` 检索 |

## 通信路线与 SQL 安全红线

插件通过 JDBC 调用游戏 SQL Server 中的**存储过程**完成全部写操作：

| 项 | 默认值 / 说明 |
|---|---|
| 容器内网地址 | `db:1433`（Docker Compose 网络内服务名） |
| 宿主机映射端口 | `127.0.0.1:33579`（Wine 部署栈）或 `33578`（原始 VM 部署），两者不同，按实际环境填写 |
| 登录用户 | `DragonNest` |
| 默认数据库 | `DNMembership` |
| 涉及库清单 | `DNMembership` / `DNWorld` / `DNGSM` / `DNStaging` / `DNServerLog` |

> **地址怎么填取决于插件的网络位置**：平台后端跑在宿主机上时连 `127.0.0.1:33579`（或对应映射端口）；只有与数据库处于同一 Docker 网络内部时才填 `db:1433`。填错网络视角会直接导致连接失败。

### SQL 操作红线

- **只用存储过程改数据**：禁止直接对游戏业务表执行 `INSERT` / `UPDATE` / `DELETE`。
- **参数化查询**：所有 SQL 参数统一使用 `?` 占位符绑定；按日滚动的日志表名（如 `CommonLogs<YYYYMMDD>`）必须经表名白名单与日期格式校验后才拼接。
- **密码切勿预哈希**：`__NX__CreateAccount` 与 `__NX__ModPassword` 接收 **6~18 位明文密码**，存储过程内部会自行计算大写 MD5。如果提前哈希再传入会造成双重哈希，玩家将永远无法登录。代码中的 `DnSqlSupport.md5Upper` 仅用于校验/比对，不可用于注册或改密入参。
- **SSH 隧道未实现**：连接档案中 `tunnelMode=tunnel` 会在保存时被显式拒绝（返回业务码 `10011`），不会静默回退为直连。

## 构建与测试

### 环境要求

- JDK 17+、Maven 3.8+、Node.js 18+
- 本仓库聚合 POM 继承 `io.github.hakigithub:gpm-parent:1.0.0-SNAPSHOT`，首次构建前先安装平台父 POM 与 SDK 到本地 Maven 仓库：

  ```powershell
  mvn -f ..\game_platform_manger\backend\pom.xml -N install
  mvn -f ..\game_platform_manger\backend\sdk\pom.xml install -DskipTests
  ```

### 构建与测试命令

前端构建产物输出到 `frontend/dist`，由 Maven `maven-resources-plugin` 在 `prepare-package` 阶段复制进 JAR 的 `ui/` 目录：

```powershell
# 1. 运行后端单元测试
mvn test

# 2. 构建前端
Push-Location frontend
npm install
npm run build       # 可选：npm run typecheck / npm run smoke
Pop-Location

# 3. 打包插件 JAR
mvn clean package -DskipTests
```

**构建产物**：`plugin-dn-core/target/plugin-dn-core-1.0.0.jar`。

> **MSSQL JDBC 驱动已内嵌**：`plugin-dn-core/pom.xml` 通过 `maven-shade-plugin` 只把
> `com.microsoft.sqlserver:mssql-jdbc`（`12.4.2.jre11`）并入插件 JAR，保留 PF4J Manifest
> （`Plugin-Id` 等五项）并通过 `ServicesResourceTransformer` 保留
> `META-INF/services/java.sql.Driver`。打出的 `plugin-dn-core-1.0.0.jar` 已包含
> `com/microsoft/sqlserver/jdbc/SQLServerDriver.class`，宿主无需额外安装驱动。
> 注意遵守 Microsoft JDBC 驱动的再分发 EULA。

### GitHub Actions 自动构建

仓库内置 [`.github/workflows/build.yml`](.github/workflows/build.yml)。push 到 `main`/`master`、Pull Request 或手动触发时，CI 会检出公开的主仓库源码安装 SDK，构建前端、运行单元测试并执行 `mvn clean package`，最后把 `plugin-dn-core/target/plugin-dn-core-1.0.0.jar` 作为 Artifact `plugin-dn-jar` 上传（保留 30 天）；推送 `v*` 标签时还会创建 GitHub Release 并附上 JAR。

打出的 JAR 已通过 `maven-shade-plugin` 内嵌 MSSQL JDBC 驱动（含 `META-INF/services/java.sql.Driver`），宿主无需另装驱动。

下载 Artifact 后放入主平台 `game_platform_manger/backend/plugins/`（或用 `scripts/deploy-plugin.sh` 热部署），即可在「插件扩展台」加载。

## 部署说明

- **游戏元数据**：主平台已内置 `backend/core/src/main/resources/games/dn.yml` 元数据文件。仓库内另有 `deploy/DnDeployConfig.java` 定义 compose 编排模板参数，但该工具类目前**未挂载到** `DnExtension.getDeployConfigs()` 扩展点，部署表单项以平台 `games/dn.yml` 与部署向导实际加载结果为准。
- **手动部署**：将插件 JAR（驱动已内嵌）放入主平台 `backend/plugins/` 后启动平台。
- **热部署**：在主平台仓库（`game_platform_manger`）的 Git Bash 中执行：

  ```bash
  PLUGIN_ID=plugin-dn JAR_NAME=plugin-dn-core-1.0.0.jar \
    bash scripts/deploy-plugin.sh --skip-build \
      --jar "D:/program/ai/gpm-workspace/plugin-dn/plugin-dn-core/target/plugin-dn-core-1.0.0.jar"
  ```

## 前端开发调试

```powershell
Set-Location frontend
npm run dev    # http://localhost:3105（strictPort），/api 代理到主平台 http://localhost:8080
```

dev 模式下通过 `http://localhost:3105/?instanceId=<实例ID>` 指定实例上下文；Wujie 模式下由主应用注入（hash 路由）。修改路由 `path` 时需同步修改 `DnExtension.getMenus()`。

## 项目结构

```text
plugin-dn/
├── pom.xml                                # 聚合父 POM（继承 gpm-parent）
├── plugin-dn-core/                        # PF4J 插件后端
│   └── src/
│       ├── main/java/com/gameplatform/plugin/dn/
│       │   ├── DnPlugin.java              # PF4J 入口
│       │   ├── DnExtension.java           # 扩展点实现与 7 项菜单声明
│       │   ├── controller/                # 概览、账号、角色、邮件、点券、封禁、日志、连接档案及在线占位控制器
│       │   ├── service/                   # 存储过程 JDBC 访问、DnSqlSupport 与连接档案（DnDbProfileService）等业务逻辑
│       │   ├── extension/                 # DnDbProfileResource 持久化模型
│       │   ├── exception/                 # 业务异常与响应处理
│       │   └── deploy/                    # DnDeployConfig（compose 参数模板）
│       └── resources/plugin.properties
└── frontend/                              # Vue 3 + Vite + Element Plus 子应用（端口 3105）
```

## 已知边界

- **在线列表与踢下线未实现**：对应接口恒返回业务码 `50101`（"通道待实测确认"）。相关存储过程名虽存在但参数签名未导出确认，不做臆测调用。
- **日志类型限制**：当前仅开放 `type=common` 日志查询，`ping` / `speedhack` 等其他日志类型未开放。
- **封禁原因字典为空**：`DNGSM.dbo.RestraintReasons` 表为空，封禁原因 ID 固定传 `0`，原因说明文本写入 `@nvcMemo` / `@nvcRestraintMessage` 参数。
- **角色分页在内存完成**：底层存储过程未提供分页参数，分页在插件内存中处理，大账号量场景需关注性能。
- **未经真实 SQL Server 端到端联调**：`P_SendDOLISMail`（74 个参数）、OUTPUT 参数、`sys.objects` 过程探测、`P_AddRestraint` 写入等均只经过过程定义核对与单元测试验证，**上线前必须在实库做完整冒烟测试**。

## 相关调研文档（位于主仓库工作目录）

以下调研资料存放在主平台仓库的 `.scratch/` 草稿目录中，未纳入版本库正式文档，仅作本地参考：

- `game_platform_manger/.scratch/plugin-research-2026-12/02-dragon-nest.md`（存储过程与库表调研）
- `game_platform_manger/.scratch/plugin-research-2026-12/10-dn-api-contract.md`（API 契约草案）
- `game_platform_manger/.scratch/plugin-research-2026-12/07-dn-and-expansion-sop.md`（扩展 SOP）

## 许可证

本仓库暂未附带 `LICENSE` 文件，默认保留所有权利。注意 `mssql-jdbc` 驱动适用微软 SQL Server JDBC 许可协议（EULA），再分发时需遵守其条款。
