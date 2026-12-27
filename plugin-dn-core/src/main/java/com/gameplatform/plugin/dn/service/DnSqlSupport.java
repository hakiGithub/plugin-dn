package com.gameplatform.plugin.dn.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Pattern;

/**
 * 龙之谷 SQL 支撑工具（纯静态，无 Spring 依赖，便于单测）。
 *
 * @author GamePlatform
 */
public final class DnSqlSupport {

    /** 账号名允许字符：字母、数字、下划线 */
    private static final Pattern ACCOUNT_NAME = Pattern.compile("^[A-Za-z0-9_]{6,18}$");

    /** 账号名长度下限 */
    public static final int ACCOUNT_NAME_MIN = 6;
    /** 账号名长度上限（存储过程 __NX__CreateAccount 的 varchar(18)） */
    public static final int ACCOUNT_NAME_MAX = 18;

    private DnSqlSupport() {
    }

    /**
     * 计算龙之谷密码哈希：<b>大写 32 位十六进制 MD5</b>。
     * <p>
     * 对应服务端算盘：{@code UPPER(substring(sys.fn_VarBinToHexStr(hashbytes('MD5', @pwd)),3,32))}。
     * 注意存储过程参数 {@code @NxLoginPwd} 必须是 <b>varchar</b>；
     * 传 nvarchar 会因字符集差异算出错误 MD5。
     * <p>
     * <b>⚠ 重要警告：此方法仅用于校验/比对，<u>不要</u>把结果传给
     * {@code __NX__CreateAccount} / {@code __NX__ModPassword}！</b>
     * 这两个存储过程接收的是 <b>6~18 位明文密码</b>，并由过程内部执行
     * {@code UPPER(substring(sys.fn_VarBinToHexStr(hashbytes('MD5', @NxLoginPwd)),3,32))} 自己算 MD5；
     * 若先在此预哈希再传进去，会被再哈希一次（双重哈希），玩家将永远登录不上。
     *
     * @param raw 明文密码
     * @return 大写 32 位 MD5；入参为 null 时返回 null
     */
    public static String md5Upper(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : hash) {
                sb.append(String.format("%02X", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 不可用", e);
        }
    }

    /**
     * MSSQL 分页片段。
     * <p>
     * <b>不能用 MySQL 的 {@code LIMIT ? OFFSET ?}</b>：SQL Server 走
     * {@code OFFSET n ROWS FETCH NEXT m ROWS ONLY}，且必须紧跟 {@code ORDER BY}
     * 才能使用（调用方负责提供 ORDER BY）。
     *
     * @param page 页码，从 1 开始
     * @param size 每页条数
     * @return 形如 {@code " OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY"}
     */
    public static String pagingClause(int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = size <= 0 ? 20 : Math.min(size, 1000);
        long offset = (long) (safePage - 1) * safeSize;
        return " OFFSET " + offset + " ROWS FETCH NEXT " + safeSize + " ROWS ONLY";
    }

    /**
     * 校验账号名：长度 6~18，只允许 {@code [A-Za-z0-9_]}。
     * <p>
     * 与存储过程 {@code __NX__CreateAccount} 的 {@code varchar(18)} 约束对齐，
     * 提前拦截可避免把非法值打到数据库。
     */
    public static boolean validAccountName(String name) {
        return name != null && ACCOUNT_NAME.matcher(name).matches();
    }
}
