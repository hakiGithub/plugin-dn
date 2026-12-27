package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 龙之谷账号业务：分页列表、注册、改密、解封。
 * <p>
 * <b>写操作全部走存储过程</b>（{@code __NX__CreateAccount} / {@code __NX__ModPassword} / {@code P_CancelRestraint}），
 * 不直接 INSERT/UPDATE {@code Accounts}。只读查询用参数化 SQL。
 *
 * <p><b>⚠ 密码传明文</b>：{@code __NX__CreateAccount} 与 {@code __NX__ModPassword} 的参数都是
 * {@code @NxLoginPwd varchar(18)} 的 <b>6~18 位明文</b>，过程内部自己做
 * {@code UPPER(MD5(...))}。调用方绝不能先做 MD5（会造成双重哈希，玩家永远登不上）。
 *
 * @author GamePlatform
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DnAccountService {

    /** 密码约束：6~18 位可见 ASCII（不含空格）。与存储过程 varchar(18) 对齐，避免代码页转换歧义。 */
    private static final Pattern PASSWORD = Pattern.compile("^[\\x21-\\x7E]{6,18}$");

    private final DnDbService dbService;

    // ==================== 列表 ====================

    /**
     * 账号分页列表。关键字按账号名模糊匹配（参数化 LIKE，绝不拼接用户输入）。
     *
     * @param keyword 账号名关键字，可空
     * @param page    页码（从 1 开始）
     * @param size    每页条数
     * @return {records,total,current,size}
     */
    public Map<String, Object> list(DnDbProfile profile, String keyword, int page, int size) {
        int safePage = DnPageResult.safePage(page);
        int safeSize = DnPageResult.safeSize(size);

        StringBuilder where = new StringBuilder();
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" WHERE AccountName LIKE ?");
            args.add("%" + keyword.trim() + "%");
        }

        List<Map<String, Object>> countRows = dbService.query(profile,
                "SELECT COUNT(*) AS total FROM DNMembership.dbo.Accounts" + where, args.toArray());
        long total = DnPageResult.countValue(countRows);

        String sql = "SELECT AccountID AS accountId, AccountName AS accountName,"
                + " AccountLevelCode AS accountLevelCode, LockFlag AS lockFlag,"
                + " LastLoginIP AS lastLoginIp, LastLoginDate AS lastLoginDate,"
                + " LastLogoutDate AS lastLogoutDate, RegisterDate AS registerDate,"
                + " CharacterMaxCount AS characterMaxCount, CharacterCreateLimit AS characterCreateLimit"
                + " FROM DNMembership.dbo.Accounts" + where
                + " ORDER BY AccountID DESC" + DnSqlSupport.pagingClause(safePage, safeSize);
        List<Map<String, Object>> records = dbService.query(profile, sql, args.toArray());
        return DnPageResult.of(records, total, safePage, safeSize);
    }

    // ==================== 注册 ====================

    /**
     * 注册账号（{@code __NX__CreateAccount}）。
     * <p>返回码：0 成功 / 1 已存在 / 2 长度错 / 3 其他。非 0 一律抛 {@link DnBusinessException}。
     *
     * @param accountName 账号名（6~18 位字母数字下划线）
     * @param password    6~18 位<b>明文</b>密码（过程内部算 MD5）
     */
    public void register(DnDbProfile profile, String accountName, String password) {
        requireValidAccountName(accountName);
        requireValidPassword(password);
        int rc = dbService.callProcedureForReturnCode(profile, DnDbService.PROC_CREATE_ACCOUNT,
                accountName, password);
        if (rc != 0) {
            throw registerFailure(rc);
        }
        log.info("龙之谷账号注册成功: accountName={}", accountName);
    }

    /** 注册返回码 → 业务异常（便于单测与复用） */
    public static DnBusinessException registerFailure(int returnCode) {
        return switch (returnCode) {
            case 1 -> new DnBusinessException(10101, "账号已存在");
            case 2 -> new DnBusinessException(10102, "账号名或密码长度不符合要求（6~18 位）");
            case 3 -> new DnBusinessException(10103, "注册失败：数据库未知错误");
            default -> new DnBusinessException(10104, "注册失败（返回码 " + returnCode + "）");
        };
    }

    // ==================== 改密 ====================

    /**
     * 修改密码（{@code __NX__ModPassword(@AccountName varchar(18), @NxLoginPwd varchar(18))}）。
     * <p>返回码：0 成功 / 1 账号不存在 / 2 其他错误。传<b>明文</b>密码，过程内部算 MD5。
     */
    public void resetPassword(DnDbProfile profile, String accountName, String password) {
        requireValidAccountName(accountName);
        requireValidPassword(password);
        int rc = dbService.callProcedureForReturnCode(profile, DnDbService.PROC_MOD_PASSWORD,
                accountName, password);
        if (rc != 0) {
            throw resetPasswordFailure(rc);
        }
        log.info("龙之谷账号改密成功: accountName={}", accountName);
    }

    /** 改密返回码 → 业务异常 */
    public static DnBusinessException resetPasswordFailure(int returnCode) {
        return switch (returnCode) {
            case 1 -> new DnBusinessException(10201, "账号不存在");
            case 2 -> new DnBusinessException(10202, "改密失败：数据库未知错误");
            default -> new DnBusinessException(10203, "改密失败（返回码 " + returnCode + "）");
        };
    }

    // ==================== 解封 ====================

    /**
     * 解除账号下所有生效中的封禁（逐条调用 {@code P_CancelRestraint}）。
     * <p>先只读查出该账号当前生效的 RestraintID，再逐个走过程取消；没有生效封禁时返回 0。
     *
     * @return 实际取消的封禁条数
     */
    public int unlock(DnDbProfile profile, String accountName) {
        requireValidAccountName(accountName);
        Integer accountId = findAccountId(profile, accountName);
        if (accountId == null) {
            throw new DnBusinessException(10301, "账号不存在");
        }
        List<Map<String, Object>> rows = dbService.query(profile,
                "SELECT RestraintID AS restraintId FROM DNMembership.dbo.Restraints"
                        + " WHERE AccountID = ? AND CancelFlag = 0"
                        + " AND GETDATE() BETWEEN StartDate AND EndDate ORDER BY RestraintID",
                accountId);
        int cancelled = 0;
        for (Map<String, Object> row : rows) {
            Object id = row.get("restraintId");
            if (!(id instanceof Number number)) {
                continue;
            }
            int rc = dbService.callProcedureForReturnCode(profile, DnDbService.PROC_CANCEL_RESTRAINT,
                    number.intValue(), 0, "插件解封（账号 " + accountName + "）");
            if (rc != 0) {
                throw cancelFailure(rc);
            }
            cancelled++;
        }
        log.info("龙之谷账号解封完成: accountName={}, cancelled={}", accountName, cancelled);
        return cancelled;
    }

    /** 取消封禁返回码 → 业务异常 */
    public static DnBusinessException cancelFailure(int returnCode) {
        return switch (returnCode) {
            case 101123 -> new DnBusinessException(10503, "要解除的封禁不存在");
            case 101124 -> new DnBusinessException(10504, "该封禁已被解除，请刷新后重试");
            default -> new DnBusinessException(10505, "解除封禁失败（返回码 " + returnCode + "）");
        };
    }

    // ==================== 校验与查询工具 ====================

    /** 只读查账号 ID（不存在返回 null） */
    public Integer findAccountId(DnDbProfile profile, String accountName) {
        List<Map<String, Object>> rows = dbService.query(profile,
                "SELECT TOP 1 AccountID AS accountId FROM DNMembership.dbo.Accounts WHERE AccountName = ?",
                accountName);
        if (rows.isEmpty()) {
            return null;
        }
        Object value = rows.get(0).get("accountId");
        return value instanceof Number n ? n.intValue() : null;
    }

    private static void requireValidAccountName(String accountName) {
        if (!DnSqlSupport.validAccountName(accountName)) {
            throw DnBusinessException.badRequest("账号名不合法：须为 6~18 位字母、数字或下划线");
        }
    }

    private static void requireValidPassword(String password) {
        if (password == null || !PASSWORD.matcher(password).matches()) {
            throw DnBusinessException.badRequest("密码不合法：须为 6~18 位可见 ASCII 字符（不含空格）");
        }
    }
}
