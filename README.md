# plugin-dn

> 龙之谷（Dragon Nest）服务器管理插件 —— 直连 MSSQL 存储过程的账号、角色、邮件、点券、封禁与日志管理。

[![Test](https://github.com/hakiGithub/plugin-dn/actions/workflows/build.yml/badge.svg)](https://github.com/hakiGithub/plugin-dn/actions/workflows/build.yml)
[![Java](https://img.shields.io/badge/Java-17-blue)](https://openjdk.org/projects/jdk/17/)
[![Node.js](https://img.shields.io/badge/Node.js-18%2B-339933)](https://nodejs.org/)
[![GamePlatform SDK](https://img.shields.io/badge/GamePlatform%20SDK-1.0.0-6f42c1)](https://central.sonatype.com/artifact/io.github.hakigithub/gpm-plugin/1.0.0)

龙之谷（Dragon Nest）服务器管理插件，为 [Game Platform Manager](https://github.com/hakiGithub/game_platform_manager) 提供基于 MSSQL 存储过程的账号、角色、邮件、点券、封禁与日志管理。

## 目录

- [基本信息](#基本信息)
- [功能特性](#功能特性)
- [环境要求](#环境要求)
- [快速开始](#快速开始)
- [部署](#部署)
- [配置说明](#配置说明)
- [设计与实现](#设计与实现)
- [开发指南](#开发指南)
- [项目结构](#项目结构)
- [已知边界](#已知边界)
- [相关链接](#相关链接)
- [贡献](#贡献)
- [许可证](#许可证)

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

## 环境要求

### 构建环境

- JDK 17+、Maven 3.8+、Node.js 18+
- 本仓库为独立聚合 POM（不继承 `gpm-parent`）。构建依赖全部从 Maven Central 解析：
  `io.github.hakigithub:gpm-plugin:1.0.0`（`provided`，传递包含 `gpm-api`）以及 Spring Boot 3.2.5 BOM，
  无需预先在本地安装平台父 POM 或 SDK。

### 运行环境

- 已部署的 [Game Platform Manager](https://github.com/hakiGithub/game_platform_manager)。
- 可访问的 SQL Server（MSSQL）实例，包含 `DNMembership` / `DNWorld` / `DNGSM` / `DNStaging` / `DNServerLog` 等库及相应存储过程。
- 插件 JAR 已内嵌 `mssql-jdbc` 驱动（`12.4.2.jre11`），宿主无需额外安装驱动；再分发需遵守 Microsoft JDBC 驱动的 EULA。

## 快速开始

### 构建与测试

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

### 持续集成

仓库内置两条互不干扰的工作流：

- **单元测试 CI（[`.github/workflows/build.yml`](.github/workflows/build.yml)，工作流名 `test`）**：push 到 `main`/`master`、提交 Pull Request 时自动触发，只从 Maven Central 解析 GamePlatform SDK 并执行 `mvn -B clean test`；**不构建前端、不打包 JAR、不上传任何产物**，推送 `v*` tag 也不会触发。
- **手动打包 JAR（[`.github/workflows/release.yml`](.github/workflows/release.yml)，工作流名 `release`）**：只在 Actions 页面手动 `Run workflow` 触发，用于功能积累一批后打包看效果。流程包含前端构建、`mvn -B clean package` 与 `plugin.properties`/`ui/index.html`/`Plugin-Id` 校验；JAR 内嵌 MSSQL JDBC 驱动（含驱动类与 `META-INF/services/java.sql.Driver` 校验）；产物只上传到该次 Actions 运行页的 **Artifacts**（名称 `plugin-dn-jar`，保留 30 天）供下载测试，**不会创建或上传到 GitHub Release**。

下载 Artifact 后放入主平台 `game_platform_manger/backend/plugins/`（或用 `scripts/deploy-plugin.sh` 热部署），即可在「插件扩展台」加载。

## 部署

- **游戏元数据**：主平台已内置 `backend/core/src/main/resources/games/dn.yml` 元数据文件。仓库内另有 `deploy/DnDeployConfig.java` 定义 compose 编排模板参数，但该工具类目前**未挂载到** `DnExtension.getDeployConfigs()` 扩展点，部署表单项以平台 `games/dn.yml` 与部署向导实际加载结果为准。
- **手动部署**：将插件 JAR（驱动已内嵌）放入主平台 `backend/plugins/` 后启动平台。
- **热部署**：在主平台仓库（`game_platform_manger`）的 Git Bash 中执行：

  ```bash
  PLUGIN_ID=plugin-dn JAR_NAME=plugin-dn-core-1.0.0.jar \
    bash scripts/deploy-plugin.sh --skip-build \
      --jar "D:/program/ai/gpm-workspace/plugin-dn/plugin-dn-core/target/plugin-dn-core-1.0.0.jar"
  ```

## 配置说明

### 数据库连接档案

插件通过 JDBC 调用游戏 SQL Server 中的**存储过程**完成全部写操作。连接档案在「账号管理」页维护，默认值：

| 项 | 默认值 / 说明 |
|---|---|
| 容器内网地址 | `db:1433`（Docker Compose 网络内服务名） |
| 宿主机映射端口 | `127.0.0.1:33579`（Wine 部署栈）或 `33578`（原始 VM 部署），两者不同，按实际环境填写 |
| 登录用户 | `DragonNest` |
| 默认数据库 | `DNMembership` |
| 涉及库清单 | `DNMembership` / `DNWorld` / `DNGSM` / `DNStaging` / `DNServerLog` |

> **地址怎么填取决于插件的网络位置**：平台后端跑在宿主机上时连 `127.0.0.1:33579`（或对应映射端口）；只有与数据库处于同一 Docker 网络内部时才填 `db:1433`。填错网络视角会直接导致连接失败。

## 设计与实现

### 通信路线

插件通过 JDBC 直连 SQL Server，全部写操作只调用存储过程（如 `__NX__CreateAccount`、`__NX__ModPassword`、`P_SendDOLISMail`、`P_ModCashBalance`、`P_AddRestraint` 等），不经过 RCON 或 HTTP API。`DnCapabilityProbe` 在首次访问时（懒探测）查询 `sys.objects` 判断各过程是否存在并按连接档案缓存，以在版本漂移时显式降级。

### SQL 操作红线

- **只用存储过程改数据**：禁止直接对游戏业务表执行 `INSERT` / `UPDATE` / `DELETE`。
- **参数化查询**：所有 SQL 参数统一使用 `?` 占位符绑定；按日滚动的日志表名（如 `CommonLogs<YYYYMMDD>`）必须经表名白名单与日期格式校验后才拼接。
- **密码切勿预哈希**：`__NX__CreateAccount` 与 `__NX__ModPassword` 接收 **6~18 位明文密码**，存储过程内部会自行计算大写 MD5。如果提前哈希再传入会造成双重哈希，玩家将永远无法登录。代码中的 `DnSqlSupport.md5Upper` 仅用于校验/比对，不可用于注册或改密入参。
- **SSH 隧道未实现**：连接档案中 `tunnelMode=tunnel` 会在保存时被显式拒绝（返回业务码 `10011`），不会静默回退为直连。

### 能力探测与降级

- `DnCapabilityProbe` 在首次访问时用参数化查询读取 `sys.objects`，判断存储过程是否存在并按连接档案缓存；`isAvailable(proc)` 供 Controller 决定功能可用性。探测失败时乐观放行（全部视为可用，由真实调用返回准确错误），只有探测成功且明确查不到该过程时才判定不可用。
- 未确认的"在线列表 / 踢下线"能力不臆测调用：相关接口保留但恒返回业务码 `50101`（"通道待实测确认"）。

## 开发指南

### 前端开发调试

```powershell
Set-Location frontend
npm run dev    # http://localhost:3105（strictPort），/api 代理到主平台 http://localhost:8080
```

dev 模式下通过 `http://localhost:3105/?instanceId=<实例ID>` 指定实例上下文；Wujie 模式下由主应用注入（hash 路由）。修改路由 `path` 时需同步修改 `DnExtension.getMenus()`。

### 数据库改动约束

- 所有 SQL 必须参数化，禁止字符串拼接；动态表名必须经过白名单与日期格式校验。
- 只用存储过程修改业务数据，禁止直接 `INSERT` / `UPDATE` / `DELETE` 游戏业务表。
- 涉及新存储过程时，先在 `DnCapabilityProbe` 登记探测，并在单元测试中覆盖降级路径。

## 项目结构

```text
plugin-dn/
├── pom.xml                                # 独立聚合 POM（无 parent，依赖由 Maven Central 解析）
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

## 相关链接

- [Game Platform Manager](https://github.com/hakiGithub/game_platform_manager) —— 宿主平台
- [GamePlatform Plugin SDK 1.0.0](https://central.sonatype.com/artifact/io.github.hakigithub/gpm-plugin/1.0.0) —— Maven Central 上的插件 SDK
- [插件登记表](https://github.com/hakiGithub/game_platform_manager/blob/main/docs/plugins.md) —— 各插件仓库与通信路线索引
- [Microsoft JDBC Driver for SQL Server](https://learn.microsoft.com/sql/connect/jdbc/microsoft-jdbc-driver-for-sql-server) —— 内嵌驱动及许可说明
- 调研笔记（主平台仓库 `.scratch/plugin-research-2026-12/`）：
  - [02-dragon-nest.md](https://github.com/hakiGithub/game_platform_manager/blob/main/.scratch/plugin-research-2026-12/02-dragon-nest.md)（存储过程与库表调研）
  - [10-dn-api-contract.md](https://github.com/hakiGithub/game_platform_manager/blob/main/.scratch/plugin-research-2026-12/10-dn-api-contract.md)（API 契约草案）
  - [07-dn-and-expansion-sop.md](https://github.com/hakiGithub/game_platform_manager/blob/main/.scratch/plugin-research-2026-12/07-dn-and-expansion-sop.md)（扩展 SOP）

## 贡献

欢迎提交 Issue 或 Pull Request。提交前请确保：

- `mvn -B clean test` 全部通过；
- 所有 SQL 参数化、写操作只走存储过程；新增过程先在 `DnCapabilityProbe` 登记并补降级测试；
- 修改菜单或路由时，`DnExtension.getMenus()` 与 `frontend/src/router/index.ts` 保持严格一致。

## 许可证

本仓库暂未附带 `LICENSE` 文件，默认保留所有权利。注意 `mssql-jdbc` 驱动适用微软 SQL Server JDBC 许可协议（EULA），再分发时需遵守其条款。
