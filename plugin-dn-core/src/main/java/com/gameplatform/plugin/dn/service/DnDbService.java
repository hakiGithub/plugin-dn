package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 龙之谷数据库访问服务。
 *
 * <p><b>安全红线</b>：
 * <ul>
 *   <li>所有 SQL 一律走 {@link PreparedStatement} / {@link CallableStatement} 的 {@code ?} 占位，
 *       禁止字符串拼接用户输入；</li>
 *   <li>密码只存在于连接阶段，<b>永不写日志、永不返回前端</b>。</li>
 * </ul>
 *
 * <p><b>业务红线</b>：龙之谷只允许通过存储过程改数据。直接
 * {@code INSERT/UPDATE} 业务表会绕过业务逻辑（{@code Accounts} 没有 cash 列；
 * 发物品需要 Mails + MaterializedItems + MailAttachItems 三表联动）。
 *
 * <p>本版为最小实现：每次取用新建连接、用完即关。<b>连接池化留到后续迭代</b>，
 * 届时按 {@link DbConnection#signature()} 判断参数变更并重建。
 *
 * @author GamePlatform
 */
@Slf4j
@Service
public class DnDbService {

    // ==================== 存储过程名常量（跨库全限定） ====================

    /** 账号库 */
    public static final String SCHEMA_MEMBERSHIP = "DNMembership";
    /** 世界库（角色/物品/邮件） */
    public static final String SCHEMA_WORLD = "DNWorld";

    /** 注册账号：@AccountName varchar(18), @NxLoginPwd varchar(18) → 0 成功 / 1 已存在 / 2 长度错 / 3 其他 */
    public static final String PROC_CREATE_ACCOUNT = SCHEMA_MEMBERSHIP + ".dbo.__NX__CreateAccount";
    /** 修改密码 */
    public static final String PROC_MOD_PASSWORD = SCHEMA_MEMBERSHIP + ".dbo.__NX__ModPassword";
    /** 点券查询（OUTPUT 参数） */
    public static final String PROC_GET_CASH_BALANCE = SCHEMA_MEMBERSHIP + ".dbo.P_GetCashBalance";
    /** 点券设置（绝对值） */
    public static final String PROC_MOD_CASH_BALANCE = SCHEMA_MEMBERSHIP + ".dbo.P_ModCashBalance";
    /** 角色查询（按账号） */
    public static final String PROC_LIST_CHARACTER_BY_ACCOUNT = SCHEMA_MEMBERSHIP + ".dbo.P_GetListCharacterByAccount";
    /** 添加封禁：@inyRestraintTargetCode 1=账号 2=角色；@inyRestraintTypeCode 1=登录阻断 2=聊天阻断 3=交易阻断 */
    public static final String PROC_ADD_RESTRAINT = SCHEMA_MEMBERSHIP + ".dbo.P_AddRestraint";
    /** 解除封禁 */
    public static final String PROC_CANCEL_RESTRAINT = SCHEMA_MEMBERSHIP + ".dbo.P_CancelRestraint";
    /** 查询账号封禁列表 */
    public static final String PROC_LIST_RESTRAINT_FOR_ACCOUNT = SCHEMA_MEMBERSHIP + ".dbo.P_GetListRestraintForAccount";
    /** 查询角色封禁列表 */
    public static final String PROC_LIST_RESTRAINT_FOR_CHARACTER = SCHEMA_MEMBERSHIP + ".dbo.P_GetListRestraintForCharacter";
    /** 发系统邮件（含金币与最多 5 组附件物品） */
    public static final String PROC_SEND_MAIL = SCHEMA_WORLD + ".dbo.P_SendDOLISMail";

    // ==================== 连接 ====================

    /**
     * 由连接档案解析出连接描述。
     * <p>
     * 本版为最小实现：直接使用档案里登记的主机/端口/用户/库。
     * SSH 隧道模式（{@code tunnelMode=tunnel}）留给后续迭代，由宿主的
     * {@code SshTunnelService} 建立本地转发后，此处只需换成 {@code 127.0.0.1:<本地端口>}。
     *
     * @param profile 连接档案
     * @return 连接描述
     */
    public DbConnection resolveConnection(DnDbProfile profile) {
        if (profile == null) {
            throw new IllegalArgumentException("连接档案为空，请先在「服务器配置」中登记数据库连接");
        }
        return DbConnection.from(
                profile.getDbHost(),
                profile.getDbPort(),
                profile.getDbUser(),
                profile.getDbPassword(),
                DbConnection.DEFAULT_DATABASE);
    }

    /**
     * 测试数据库连通性（建连 + {@code SELECT 1}）。
     *
     * @param profile 连接档案
     * @return 是否连通
     */
    public boolean testConnection(DnDbProfile profile) {
        DbConnection conn = resolveConnection(profile);
        log.info("测试龙之谷数据库连接: {}", conn);
        try (Connection c = open(conn);
             PreparedStatement ps = c.prepareStatement("SELECT 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next();
        } catch (SQLException e) {
            log.warn("龙之谷数据库连接失败: {} - {}", conn, e.getMessage());
            return false;
        }
    }

    /**
     * 执行只读查询。
     *
     * @param profile 连接档案
     * @param sql     SQL，必须使用 {@code ?} 占位
     * @param params  参数值，按顺序绑定
     * @return 行列表，每行为「列名 → 值」（保持列顺序）
     */
    public List<Map<String, Object>> query(DnDbProfile profile, String sql, Object... params) {
        requirePlaceholderSql(sql);
        DbConnection conn = resolveConnection(profile);
        try (Connection c = open(conn);
             PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return readRows(rs);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("龙之谷查询失败: " + e.getMessage(), e);
        }
    }

    /**
     * 调用存储过程并读取第一个结果集。
     *
     * @param profile 连接档案
     * @param proc    跨库全限定过程名（用本类的 {@code PROC_*} 常量）
     * @param params  入参值，按顺序绑定为 {@code ?}
     * @return 行列表
     */
    public List<Map<String, Object>> callProcedure(DnDbProfile profile, String proc, Object... params) {
        requireKnownProcedure(proc);
        DbConnection conn = resolveConnection(profile);
        String call = "{call " + proc + placeholders(params.length) + "}";
        try (Connection c = open(conn);
             CallableStatement cs = c.prepareCall(call)) {
            bind(cs, params);
            boolean hasResult = cs.execute();
            if (!hasResult) {
                // 过程只返回返回码（如注册成功），包成单行方便调用方统一处理
                List<Map<String, Object>> single = new ArrayList<>(1);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("returnCode", cs.getUpdateCount());
                single.add(row);
                return single;
            }
            try (ResultSet rs = cs.getResultSet()) {
                return readRows(rs);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("龙之谷存储过程调用失败 [" + proc + "]: " + e.getMessage(), e);
        }
    }

    /**
     * 调用存储过程读取整型返回值（如 {@code __NX__CreateAccount} 的 0/1/2/3）。
     */
    public int callProcedureForReturnCode(DnDbProfile profile, String proc, Object... params) {
        requireKnownProcedure(proc);
        DbConnection conn = resolveConnection(profile);
        String call = "{? = call " + proc + placeholders(params.length) + "}";
        try (Connection c = open(conn);
             CallableStatement cs = c.prepareCall(call)) {
            cs.registerOutParameter(1, Types.INTEGER);
            for (int i = 0; i < params.length; i++) {
                cs.setObject(i + 2, params[i]);
            }
            cs.execute();
            return cs.getInt(1);
        } catch (SQLException e) {
            throw new IllegalStateException("龙之谷存储过程调用失败 [" + proc + "]: " + e.getMessage(), e);
        }
    }

    /**
     * 调用带一个整型 OUTPUT 参数的存储过程，同时读取过程返回码与输出值。
     * <p>
     * 龙之谷若干过程把结果放在 OUTPUT 参数里而不是结果集中，例如
     * {@code P_GetCashBalance(@intAccountID, @nvcAccountName, @intCashBalance OUTPUT)}、
     * {@code P_AddRestraint(..., @intRestraintID OUTPUT)}。
     * 用 {@link #callProcedure} 或 {@link #callProcedureForReturnCode} 都拿不到这些值。
     *
     * @param profile         连接档案
     * @param proc            跨库全限定过程名（用本类的 {@code PROC_*} 常量）
     * @param outputParamIndex OUTPUT 参数在过程参数列表中的位置（从 1 开始，不含返回值）
     * @param params          与过程参数一一对应的入参；OUTPUT 位置传 {@code null} 占位
     * @return 过程返回码 + OUTPUT 整型值（数据库返回 NULL 时为 null）
     */
    public ProcedureOutput callProcedureWithIntOutput(DnDbProfile profile, String proc,
                                                      int outputParamIndex, Object... params) {
        requireKnownProcedure(proc);
        if (params == null || outputParamIndex < 1 || outputParamIndex > params.length) {
            throw new IllegalArgumentException("OUTPUT 参数位置非法: " + outputParamIndex);
        }
        DbConnection conn = resolveConnection(profile);
        String call = "{? = call " + proc + placeholders(params.length) + "}";
        try (Connection c = open(conn);
             CallableStatement cs = c.prepareCall(call)) {
            cs.registerOutParameter(1, Types.INTEGER);
            cs.registerOutParameter(outputParamIndex + 1, Types.INTEGER);
            for (int i = 0; i < params.length; i++) {
                if (i == outputParamIndex - 1) {
                    continue;
                }
                cs.setObject(i + 2, params[i]);
            }
            cs.execute();
            int returnCode = cs.getInt(1);
            int output = cs.getInt(outputParamIndex + 1);
            boolean wasNull = cs.wasNull();
            return new ProcedureOutput(returnCode, wasNull ? null : output);
        } catch (SQLException e) {
            throw new IllegalStateException("龙之谷存储过程调用失败 [" + proc + "]: " + e.getMessage(), e);
        }
    }

    /**
     * 带 OUTPUT 整型参数的过程调用结果。
     *
     * @param returnCode  存储过程 RETURN 值（0 通常表示成功）
     * @param outputValue OUTPUT 整型参数值（可能为 null）
     */
    public record ProcedureOutput(int returnCode, Integer outputValue) {
    }

    // ==================== 内部工具 ====================

    private Connection open(DbConnection conn) throws SQLException {
        return DriverManager.getConnection(conn.jdbcUrl(), conn.user(), conn.password());
    }

    private static void bind(PreparedStatement ps, Object... params) throws SQLException {
        if (params == null) {
            return;
        }
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
    }

    private static List<Map<String, Object>> readRows(ResultSet rs) throws SQLException {
        List<Map<String, Object>> rows = new ArrayList<>();
        ResultSetMetaData meta = rs.getMetaData();
        int columnCount = meta.getColumnCount();
        while (rs.next()) {
            Map<String, Object> row = new LinkedHashMap<>(columnCount);
            for (int i = 1; i <= columnCount; i++) {
                row.put(meta.getColumnLabel(i), rs.getObject(i));
            }
            rows.add(row);
        }
        return rows;
    }

    /** 生成 (?, ?, ...) 占位串，空参数时返回空串 */
    private static String placeholders(int count) {
        if (count <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append(i == 0 ? "(?" : ", ?");
        }
        return sb.append(')').toString();
    }

    /** 拒绝看起来像拼接出来的 SQL（只允许 ? 占位，不含字面量引号） */
    private static void requirePlaceholderSql(String sql) {
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("SQL 为空");
        }
        if (sql.indexOf('\'') >= 0) {
            throw new IllegalArgumentException("SQL 中不允许出现字面量引号，请使用 ? 参数化绑定");
        }
    }

    /** 只允许调用本类白名单内的存储过程，避免任意过程执行 */
    private static void requireKnownProcedure(String proc) {
        if (proc == null) {
            throw new IllegalArgumentException("存储过程名为空");
        }
        boolean known = switch (proc) {
            case PROC_CREATE_ACCOUNT, PROC_MOD_PASSWORD, PROC_GET_CASH_BALANCE, PROC_MOD_CASH_BALANCE,
                 PROC_LIST_CHARACTER_BY_ACCOUNT, PROC_ADD_RESTRAINT, PROC_CANCEL_RESTRAINT,
                 PROC_LIST_RESTRAINT_FOR_ACCOUNT, PROC_LIST_RESTRAINT_FOR_CHARACTER, PROC_SEND_MAIL -> true;
            default -> false;
        };
        if (!known) {
            throw new IllegalArgumentException("未登记的存储过程: " + proc);
        }
    }
}
