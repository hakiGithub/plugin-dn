package com.gameplatform.plugin.dn.extension;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * 龙之谷数据库连接档案业务字段（复刻 DNF-TW 插件的 {@code DbProfileSpec} 字段集）。
 *
 * <p>人工登记的 SQL Server 连接，可关联平台实例（关联即接管）或独立纳管平台外的服务器。
 *
 * <p>敏感字段（{@code dbPassword} / {@code sshPassword} / {@code sshPrivateKey}）明文存储
 * （与平台主机凭据先例一致），但 API 不回传明文，仅返回是否已设置；更新时传空表示保留旧值。
 *
 * <p><b>端口必须分清两者，不要混用：</b>
 * <ul>
 *   <li>宿主侧（直连模式）走 compose 里发布的 <b>33579</b> —— 龙之谷服务端仓库
 *       {@code wine-docker/docker-compose.yml} 把 SQL Server 绑成
 *       {@code 127.0.0.1:33579:1433}，只监听回环，需 SSH 隧道或同机访问；</li>
 *   <li>容器内网（服务端所在 docker 网络）是 <b>{@code db:1433}</b> —— 由
 *       {@code DN_DB_HOST=db} / {@code DN_DB_PORT=1433} 注入给 Wine 端服务进程。</li>
 * </ul>
 *
 * <p>因此默认 {@code direct} 直连主机 {@code "db"}、端口 {@code 1433} 只对「插件后端与
 * 服务端同处一个 compose 网络」的场景成立；从平台宿主机直连应改为
 * {@code dbHost=127.0.0.1} / {@code dbPort=33579}（或走 SSH 隧道模式）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DnDbProfile {

    /** 数据库地址：直连模式为实际地址（容器内网 DB 服务名 {@code db}）；隧道模式为 SSH 远端目标 */
    private String dbHost = "db";

    /** 数据库端口：容器内网 {@code 1433}；宿主机发布端口是 {@code 33579}，不要混用 */
    private Integer dbPort = 1433;

    /** 数据库用户（与 {@code DN_DB_USER} 默认值一致） */
    private String dbUser = "DragonNest";

    /** 数据库密码（敏感：不回传，更新留空保留） */
    private String dbPassword;

    /** 驱动类型：mssql（SQL Server，本游戏固定） */
    private String dbDriver = "mssql";

    /** 通道模式：direct（默认，直连）| tunnel（SSH 隧道） */
    private String tunnelMode = "direct";

    /** SSH 主机地址（隧道模式必填） */
    private String sshHost;

    /** SSH 端口（隧道模式） */
    private Integer sshPort = 22;

    /** SSH 用户（隧道模式必填） */
    private String sshUser;

    /** SSH 密码（敏感：不回传，更新留空保留；与 sshPrivateKey 至少一项） */
    private String sshPassword;

    /** SSH 私钥内容，OpenSSH/PEM（敏感：不回传，更新留空保留） */
    private String sshPrivateKey;

    /** 关联的平台实例 ID（可选）：关联后该实例的请求一律走本档案（接管语义） */
    private Long linkedInstanceId;
}
