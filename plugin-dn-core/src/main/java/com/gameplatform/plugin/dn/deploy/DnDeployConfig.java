package com.gameplatform.plugin.dn.deploy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 龙之谷 50 版 {@code docker-compose} 部署配置节。
 *
 * <p>结构必须与平台 {@code games/*.yml} 的 {@code dockerCompose} 节完全同构
 * （{@code workingDir} / {@code composeTemplate} / {@code variables} /
 * {@code namedVolumes}），因为合并语义是<b>整节替换、零转换</b>。
 *
 * <p>模板改写自参考工程 {@code F:\game\dn\50\wine-docker\docker-compose.yml}
 * （只读参考，未修改）。与原文件的关键差异：
 * <ul>
 *   <li><b>全部 {@code external: true} 卷改为命名卷</b>（{@code dn-*} 前缀）。
 *       原文件引用了 7 个外部卷（{@code dn50-ext4-*} / {@code dn50-world-case_*} /
 *       {@code wine-docker_dn-wine-prefix}），这些是手工 {@code docker volume create}
 *       出来的，平台实例部署时无法保证存在，直接 {@code up} 会失败。
 *       命名卷由 compose 自动创建，实例删除时可随 {@code namedVolumes} 一并清理；</li>
 *   <li>镜像不再 {@code build}，改为变量 {@code ${DN_IMAGE}} —— 平台实例只能 {@code pull}，
 *       构建上下文（Dockerfile + Wine 前缀 + 服务端二进制）不在插件里，需预构建并推送到私有仓库；</li>
 *   <li>保留 {@code stdin_open: true}（Wine 端启动脚本依赖非阻塞 stdin 的修复行为）；
 *       {@code tty} 与本游戏无关，不设。</li>
 * </ul>
 */
public final class DnDeployConfig {

    /** 数据库镜像：SQL Server 2019（龙之谷 50 版服务端驱动兼容性基线） */
    public static final String DB_IMAGE = "mcr.microsoft.com/mssql/server:2019-latest";

    /** 默认的服务端（Wine）镜像：需自行预构建并推送 */
    public static final String DEFAULT_DN_IMAGE = "gpm/dn50-wine:latest";

    /** 数据库用户默认值（与 {@code DN_DB_USER} 约定一致） */
    public static final String DEFAULT_DB_USER = "DragonNest";

    private DnDeployConfig() {
    }

    /**
     * 构建整节配置。返回的是可直接交给 {@code DeployConfigDeclaration} 的 Map。
     */
    public static Map<String, Object> build() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("composeTemplate", composeTemplate());
        config.put("variables", variables());
        config.put("namedVolumes", namedVolumes());
        return config;
    }

    /**
     * compose 模板。
     *
     * <p>两个服务：
     * <ul>
     *   <li>{@code db} —— SQL Server 2019，发布到宿主机 {@code 33579}（与原参考工程一致）。
     *       容器内网仍是 {@code db:1433}，供 {@code dndb} 连接；</li>
     *   <li>{@code dndb} —— Wine 端龙之谷服务端（SMEX 面板 / 游戏进程），
     *       {@code hostname: localhost} 是必须的：旧版服务端把
     *       {@code gethostbyname(gethostname())} 的结果下发给客户端，Wine 会把自定义
     *       hostname 解析成 docker bridge IP，导致客户端连不上。</li>
     * </ul>
     *
     * <p><b>游戏数据（{@code .bak} 备份文件）不要塞进镜像</b>：5 个数据库
     * （{@code DNMembership} / {@code DNWorld} / {@code DNServerLog} / {@code DNStaging} /
     * {@code DNGSM}）建议通过平台的 {@code CloudDriveService} 拉取到挂载目录后再还原，
     * 镜像保持通用、可跨实例复用。
     */
    static String composeTemplate() {
        return """
                services:
                  db:
                    image: mcr.microsoft.com/mssql/server:2019-latest
                    container_name: ${CONTAINER_NAME}-db
                    restart: unless-stopped
                    environment:
                      ACCEPT_EULA: "Y"
                      MSSQL_SA_PASSWORD: ${SA_PASSWORD}
                      MSSQL_PID: Developer
                      DN_DB_USER: ${DN_DB_USER}
                      DN_DB_PASSWORD: ${DN_DB_PASSWORD}
                      # 单节点小规模部署：限制 buffer pool，避免 SQL Server 随宿主内存膨胀
                      MSSQL_MEMORY_LIMIT_MB: "384"
                    volumes:
                      - dn-db-mssql:/var/opt/mssql
                      # 5 个 .bak 数据库文件建议由 CloudDriveService 拉取到此，不塞进镜像
                      - dn-db-backup:/backup
                    ports:
                      # 宿主侧端口 33579；容器内网是 db:1433，两者不要混淆
                      - "127.0.0.1:${DB_HOST_PORT}:1433"
                    healthcheck:
                      test:
                        - CMD-SHELL
                        - /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -P "$${MSSQL_SA_PASSWORD}" -C -b -d master -Q "SELECT 1"
                      interval: 5s
                      timeout: 10s
                      retries: 60
                      start_period: 120s

                  dndb:
                    # 需预构建并推送到私有仓库后，把 DN_IMAGE 指向该仓库标签；
                    # 平台实例只会 pull，不会 build（构建上下文不在插件内）。
                    image: ${DN_IMAGE}
                    container_name: ${CONTAINER_NAME}
                    # 旧版服务端把 gethostbyname(gethostname()) 下发给客户端，
                    # 必须是 localhost，否则 Wine 回落到 docker bridge IP
                    hostname: localhost
                    restart: unless-stopped
                    stdin_open: true
                    cap_add:
                      - SYS_PTRACE
                    security_opt:
                      - seccomp=unconfined
                    stop_grace_period: 60s
                    # 实测 ~4.1GiB 常驻 + ~3.3GiB swap，无 OOM；宿主需 >=6GiB swap
                    mem_limit: 4608m
                    memswap_limit: 10240m
                    cpus: 4
                    depends_on:
                      db:
                        condition: service_healthy
                    ports:
                      # 只有游戏流量对外发布；管理面板保持回环
                      - "127.0.0.1:18650:18650"
                      - "14300:14300"
                      - "14302:14301"
                      - "14400:14400"
                      - "14500:14500"
                      - "15100:15100/udp"
                      - "15101:15101/udp"
                      - "15102:15102/udp"
                      - "15103:15103/udp"
                      - "15104:15104/udp"
                    volumes:
                      - dn-server-root:/srv:ro
                      - dn-gameres:/gameres:ro
                      - dn-wine-prefix-shared:/baseprefix:ro
                      - dn-wine-prefix:/wineprefix
                      - dn-logs:/var/log/smex
                      # /run/smex 每次启动从 /srv 重建，只持久化原生日志
                      - dn-logs:/run/smex/log
                    environment:
                      # 容器内网数据库地址：db:1433（宿主侧是 127.0.0.1:33579，不要混用）
                      DN_DB_HOST: db
                      DN_DB_PORT: "1433"
                      DN_DB_USER: ${DN_DB_USER}
                      DN_DB_PASSWORD: ${DN_DB_PASSWORD}
                      DN_DB_NAME: DNMembership
                      DN_LOG_DB: DNServerLog
                      SMEX_RESOURCE: 'Z:\\gameres'
                      SMEX_ROOT: /srv
                      SMEX_OUT: /run/smex
                      SMEX_LOGS: /var/log/smex
                      SMEX_PANEL_PORT: "18650"
                      SMEX_VILLAGE_PORT: "14400"
                      SMEX_HEAVY_SERVERS_EXCLUSIVE: "0"
                      SMEX_GAME_OPEN_COUNT: "0"
                      SMEX_LAUNCHER: /opt/wine-devel/bin/wine
                      WINEARCH: win64
                      WINEPREFIX: /wineprefix
                      WINEDEBUG: -all
                      DISPLAY: ':99'
                      WINEDLLOVERRIDES: "odbc32=n;iphlpapi=n,b"

                volumes:
                  dn-db-mssql:
                  dn-db-backup:
                  dn-server-root:
                  dn-gameres:
                  dn-wine-prefix-shared:
                  dn-wine-prefix:
                  dn-logs:
                """;
    }

    static List<String> namedVolumes() {
        return List.of(
                "dn-db-mssql",
                "dn-db-backup",
                "dn-server-root",
                "dn-gameres",
                "dn-wine-prefix-shared",
                "dn-wine-prefix",
                "dn-logs"
        );
    }

    static List<Map<String, Object>> variables() {
        return List.of(
                var("SA_PASSWORD", "SA 密码", "password", null, true, true,
                        "SQL Server sa 账户密码。必填：SQL Server 2019 要求密码满足复杂度策略，"
                                + "否则容器会启动即退出。"),
                var("DN_DB_USER", "数据库用户", "string", DEFAULT_DB_USER, false, false,
                        "龙之谷服务端连接数据库所用账户，默认 DragonNest。"),
                var("DN_DB_PASSWORD", "数据库密码", "password", null, true, false,
                        "龙之谷服务端数据库账户密码，DB 初始化与 dndb 连接共用，必须一致。"),
                var("DN_IMAGE", "服务端镜像", "string", DEFAULT_DN_IMAGE, false, false,
                        "Wine 端龙之谷服务端镜像。平台只 pull 不 build，"
                                + "需预先构建并推送到可访问的镜像仓库后再填此值。"),
                var("CONTAINER_NAME", "容器名称", "string", "dn-server", false, true,
                        "Docker 容器名前缀，同一主机上多实例时必须唯一。"),
                var("DB_HOST_PORT", "数据库宿主端口", "integer", "33579", false, false,
                        "SQL Server 发布到宿主机的端口（仅绑定回环）。"
                                + "容器内网仍是 db:1433，两者不要混淆。")
        );
    }

    private static Map<String, Object> var(String name, String label, String type, String defaultValue,
                                           boolean required, boolean hidden, String description) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("name", name);
        v.put("label", label);
        v.put("type", type);
        if (defaultValue != null) {
            v.put("defaultValue", defaultValue);
        }
        v.put("required", required);
        v.put("hidden", hidden);
        v.put("description", description);
        return v;
    }
}
