package com.gameplatform.plugin.dn.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 龙之谷数据库连接描述（不可变）。
 * <p>
 * 一个连接 = 主机 + 端口 + 用户 + 密码 + 默认库。龙之谷有 5 个业务库
 * （DNMembership / DNWorld / DNGSM / DNStaging / DNServerLog），
 * 共用同一个 SQL Server 实例，因此 {@code database} 只是"默认库"，
 * 跨库访问用 {@code 库名.dbo.过程名} 的全限定写法。
 * <p>
 * 端口约定：
 * <ul>
 *   <li>容器内网（compose 服务名）：{@code db:1433}</li>
 *   <li>宿主机映射：{@code 127.0.0.1:33579}（Wine 栈）/ {@code 33578}（原始 VM）</li>
 * </ul>
 *
 * @param host     数据库主机
 * @param port     数据库端口
 * @param user     登录用户
 * @param password 登录密码
 * @param database 默认库名
 * @author GamePlatform
 */
public record DbConnection(String host, int port, String user, String password, String database) {

    /** 龙之谷默认账号库 */
    public static final String DEFAULT_DATABASE = "DNMembership";
    /** 龙之谷默认登录用户 */
    public static final String DEFAULT_USER = "DragonNest";
    /** SQL Server 容器内网标准端口 */
    public static final int MSSQL_CONTAINER_PORT = 1433;

    /**
     * JDBC URL。
     * <p>
     * {@code encrypt=false;trustServerCertificate=true} 是龙之谷私服的通行配置
     * （服务端原生不带有效证书），生产环境如需 TLS 自行覆盖。
     */
    public String jdbcUrl() {
        return "jdbc:sqlserver://" + host + ":" + port
                + ";databaseName=" + database
                + ";encrypt=false;trustServerCertificate=true;loginTimeout=10";
    }

    /**
     * 连接签名：host|port|user|password|database 的 SHA-256 前 16 位十六进制。
     * <p>
     * 用作连接失效判定：签名变化说明连接参数被改过，旧连接必须重建。
     * 注意签名包含密码，<b>不得写入日志或返回给前端</b>。
     */
    public String signature() {
        String raw = host + "|" + port + "|" + user + "|" + password + "|" + database;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", hash[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 是 JDK 必备算法，正常不会走到这里
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 从连接档案（DnDbProfile）构造，缺省值兜底 */
    public static DbConnection from(String host, Integer port, String user, String password, String database) {
        String h = (host == null || host.isBlank()) ? "db" : host.trim();
        int p = (port == null || port <= 0) ? MSSQL_CONTAINER_PORT : port;
        String u = (user == null || user.isBlank()) ? DEFAULT_USER : user.trim();
        String d = (database == null || database.isBlank()) ? DEFAULT_DATABASE : database.trim();
        return new DbConnection(h, p, u, password, d);
    }

    /** 打码后的可日志表示：密码永不出现 */
    @Override
    public String toString() {
        return "DbConnection[" + host + ":" + port + "/" + database + ", user=" + user + ", password=***]";
    }
}
