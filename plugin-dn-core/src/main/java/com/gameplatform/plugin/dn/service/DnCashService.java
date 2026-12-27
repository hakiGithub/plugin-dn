package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 龙之谷点券（Cash）业务。
 * <p>
 * <b>⚠ Accounts 表没有 cash 列</b>：余额只能通过 {@code P_GetCashBalance} 的 OUTPUT 参数读取，
 * 设置只能通过 {@code P_ModCashBalance}（绝对值）写入。绝不直接 UPDATE 业务表。
 *
 * @author GamePlatform
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DnCashService {

    private final DnDbService dbService;

    /**
     * 查询点券余额。
     * <p>{@code P_GetCashBalance(@intAccountID, @nvcAccountName, @intCashBalance OUTPUT)}：
     * @intAccountID 传 0，过程内部按账号名反查 AccountID。
     *
     * @return 当前余额（过程输出为 NULL 时按 0 处理）
     */
    public int getBalance(DnDbProfile profile, String accountName) {
        requireValidAccountName(accountName);
        // 过程对不存在的账号会静默返回余额 0，这里先只读确认账号存在，避免把「查无此人」误显示成 0
        Integer accountId = findAccountId(profile, accountName);
        if (accountId == null) {
            throw new DnBusinessException(10606, "账号不存在");
        }
        DnDbService.ProcedureOutput output = dbService.callProcedureWithIntOutput(profile,
                DnDbService.PROC_GET_CASH_BALANCE, 3, accountId, accountName, null);
        if (output.returnCode() != 0) {
            throw new DnBusinessException(10601,
                    "查询点券余额失败（返回码 " + output.returnCode() + "）");
        }
        return output.outputValue() == null ? 0 : output.outputValue();
    }

    /**
     * 设置点券余额（绝对值，{@code P_ModCashBalance(@nvcAccountName, @intCashBalance)}）。
     *
     * @param balance 目标余额（>= 0）
     * @return 已设置的余额
     */
    public int setBalance(DnDbProfile profile, String accountName, int balance) {
        requireValidAccountName(accountName);
        if (balance < 0) {
            throw DnBusinessException.badRequest("点券余额不能为负数");
        }
        int rc = dbService.callProcedureForReturnCode(profile, DnDbService.PROC_MOD_CASH_BALANCE,
                accountName, balance);
        if (rc != 0) {
            throw modBalanceFailure(rc);
        }
        log.info("龙之谷点券设置成功: accountName={}, balance={}", accountName, balance);
        return balance;
    }

    /** 设置点券返回码 → 业务异常 */
    public static DnBusinessException modBalanceFailure(int returnCode) {
        return switch (returnCode) {
            case 101197 -> new DnBusinessException(10602, "账号不存在");
            case 101199 -> new DnBusinessException(10603, "点券余额刚被其他操作修改，请稍后重试");
            case 100 -> new DnBusinessException(10604, "设置点券失败：系统错误（请查看 ErrorLogs）");
            default -> new DnBusinessException(10605, "设置点券失败（返回码 " + returnCode + "）");
        };
    }

    private static void requireValidAccountName(String accountName) {
        if (!DnSqlSupport.validAccountName(accountName)) {
            throw DnBusinessException.badRequest("账号名不合法：须为 6~18 位字母、数字或下划线");
        }
    }

    private Integer findAccountId(DnDbProfile profile, String accountName) {
        List<Map<String, Object>> rows = dbService.query(profile,
                "SELECT TOP 1 AccountID AS accountId FROM DNMembership.dbo.Accounts WHERE AccountName = ?",
                accountName);
        if (rows.isEmpty()) {
            return null;
        }
        Object value = rows.get(0).get("accountId");
        return value instanceof Number n ? n.intValue() : null;
    }
}
