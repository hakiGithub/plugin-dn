package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 龙之谷封禁 / 限制业务（{@code DNMembership} 的 Restraints 族过程）。
 * <p>
 * 参数语义（调研 §3 + 过程定义）：
 * <ul>
 *   <li>targetCode：1=账号，2=角色；</li>
 *   <li>typeCode：1=登录阻断，2=聊天阻断，3=交易阻断；</li>
 *   <li>{@code P_AddRestraint} 的 {@code @intRestraintReasonID} 引用 DNGSM.RestraintReasons，
 *       但该字典当前为空、且 Restraints 表未发现指向它的外键 → 固定传 0，
 *       把界面填写的 reason 文本写入 {@code @nvcMemo} 与 {@code @nvcRestraintMessage}；</li>
 *   <li>{@code @intAdminID} 按过程注释「服务直接封禁传 0」固定 0；</li>
 *   <li>{@code duration} 单位为<b>天</b>：null → 默认 7 天；0 → 永久（EndDate 取 smalldatetime 上限 2079-06-06）；负数非法。</li>
 * </ul>
 * 写操作只走 {@code P_AddRestraint} / {@code P_CancelRestraint}；列表走 {@code P_GetListRestraintFor*}。
 * 取消接口按契约用 targetName + targetCode + typeCode 定位，因此先只读查询 Restraints 取 RestraintID。
 *
 * @author GamePlatform
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DnRestraintService {

    public static final int TARGET_ACCOUNT = 1;
    public static final int TARGET_CHARACTER = 2;
    public static final int TYPE_LOGIN = 1;
    public static final int TYPE_CHAT = 2;
    public static final int TYPE_TRADE = 3;

    /** duration 缺省时的默认天数 */
    public static final int DEFAULT_DURATION_DAYS = 7;

    /** smalldatetime 最大值（永久封禁的 EndDate 上限） */
    private static final LocalDateTime MAX_END = LocalDateTime.of(2079, 6, 6, 23, 59);

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DnDbService dbService;

    /** 封禁新增结果 */
    public record AddResult(Integer restraintId, int returnCode, String startDate, String endDate, String message) {
    }

    /** 解除封禁结果 */
    public record CancelResult(int restraintId, int returnCode, String message) {
    }

    private record Target(Integer accountId, Long characterId) {
    }

    // ==================== 列表 ====================

    /**
     * 查询某账号/角色当前生效中的封禁列表（{@code P_GetListRestraintForAccount/ForCharacter}）。
     * <p>过程在无记录时返回 101111/101112 且无结果集 → 这里返回空列表。
     *
     * @return 列表项：targetCode,targetName,typeCode,typeName,reasonId,message,startDate,endDate
     */
    public List<Map<String, Object>> list(DnDbProfile profile, int targetCode, String targetName) {
        validateTargetCode(targetCode);
        String name = requireTargetName(targetName);
        Target target = resolveTarget(profile, targetCode, name);

        List<Map<String, Object>> rows;
        if (targetCode == TARGET_ACCOUNT) {
            rows = dbService.callProcedure(profile, DnDbService.PROC_LIST_RESTRAINT_FOR_ACCOUNT,
                    target.accountId());
        } else {
            rows = dbService.callProcedure(profile, DnDbService.PROC_LIST_RESTRAINT_FOR_CHARACTER,
                    toIntCharacterId(target.characterId()));
        }
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            if (!row.containsKey("RestraintTypeCode")) {
                // 过程无结果集时 callProcedure 会包一行 {returnCode:...}，跳过
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("targetCode", targetCode);
            item.put("targetName", name);
            Object typeCode = row.get("RestraintTypeCode");
            item.put("typeCode", typeCode);
            item.put("typeName", typeName(typeCode instanceof Number n ? n.intValue() : null));
            item.put("reasonId", row.get("RestraintReasonID"));
            item.put("message", row.get("RestraintMessage"));
            item.put("startDate", format(row.get("StartDate")));
            item.put("endDate", format(row.get("EndDate")));
            result.add(item);
        }
        return result;
    }

    // ==================== 新增封禁 ====================

    /**
     * 新增封禁（{@code P_AddRestraint}）。
     *
     * @param duration 天数：null=默认 7 天；0=永久；负数非法
     */
    public AddResult add(DnDbProfile profile, String targetName, int targetCode, int typeCode,
                         String reason, Integer duration) {
        validateTargetCode(targetCode);
        validateTypeCode(typeCode);
        String name = requireTargetName(targetName);
        if (duration != null && duration < 0) {
            throw DnBusinessException.badRequest("封禁时长不能为负数（单位：天；0 表示永久）");
        }
        Target target = resolveTarget(profile, targetCode, name);

        LocalDateTime start = LocalDateTime.now().withSecond(0).withNano(0);
        LocalDateTime end;
        if (duration == null) {
            end = start.plusDays(DEFAULT_DURATION_DAYS);
        } else if (duration == 0) {
            end = MAX_END;
        } else {
            end = start.plusDays(duration);
        }
        if (end.isAfter(MAX_END)) {
            end = MAX_END;
        }

        String memo = clip(reason, 300, "管理员操作");
        String message = clip(reason, 300, "管理员限制");

        // 参数顺序严格按 P_AddRestraint 定义；第 11 个 @intRestraintID 是 OUTPUT
        Object[] params = new Object[11];
        params[0] = (byte) targetCode;          // @inyRestraintTargetCode
        params[1] = target.accountId();         // @intAccountID（角色目标时为 null）
        params[2] = target.characterId();       // @inbCharacterID（账号目标时为 null）
        params[3] = 0;                          // @intRestraintReasonID（字典为空，固定 0）
        params[4] = (byte) typeCode;            // @inyRestraintTypeCode
        params[5] = 0;                          // @intAdminID（服务直接封禁传 0）
        params[6] = memo;                       // @nvcMemo
        params[7] = message;                    // @nvcRestraintMessage
        params[8] = Timestamp.valueOf(start);   // @sdtStartDate
        params[9] = Timestamp.valueOf(end);     // @sdtEndDate
        params[10] = null;                      // @intRestraintID OUTPUT 占位

        DnDbService.ProcedureOutput output = dbService.callProcedureWithIntOutput(profile,
                DnDbService.PROC_ADD_RESTRAINT, 11, params);
        if (output.returnCode() != 0) {
            throw addFailure(output.returnCode());
        }
        log.info("龙之谷新增封禁成功: targetCode={}, targetName={}, typeCode={}, restraintId={}, end={}",
                targetCode, name, typeCode, output.outputValue(), end);
        return new AddResult(output.outputValue(), output.returnCode(),
                start.format(TIME_FORMAT), end.format(TIME_FORMAT), "封禁已生效");
    }

    // ==================== 解除封禁 ====================

    /**
     * 解除指定类型封禁（按 targetName + targetCode + typeCode 定位生效中的 RestraintID，再调 {@code P_CancelRestraint}）。
     */
    public CancelResult cancel(DnDbProfile profile, String targetName, int targetCode, int typeCode) {
        validateTargetCode(targetCode);
        validateTypeCode(typeCode);
        String name = requireTargetName(targetName);
        Target target = resolveTarget(profile, targetCode, name);

        String idColumn = targetCode == TARGET_ACCOUNT ? "AccountID" : "CharacterID";
        Object targetId = targetCode == TARGET_ACCOUNT ? target.accountId() : target.characterId();
        List<Map<String, Object>> rows = dbService.query(profile,
                "SELECT TOP 1 RestraintID AS restraintId FROM DNMembership.dbo.Restraints"
                        + " WHERE RestraintTargetCode = ? AND RestraintTypeCode = ? AND CancelFlag = 0"
                        + " AND GETDATE() BETWEEN StartDate AND EndDate AND " + idColumn + " = ?"
                        + " ORDER BY RestraintID DESC",
                targetCode, typeCode, targetId);
        if (rows.isEmpty()) {
            throw new DnBusinessException(10505, "没有找到生效中的对应封禁记录");
        }
        Object value = rows.get(0).get("restraintId");
        if (!(value instanceof Number n)) {
            throw new DnBusinessException(10505, "封禁记录 ID 解析失败");
        }
        int restraintId = n.intValue();
        int rc = dbService.callProcedureForReturnCode(profile, DnDbService.PROC_CANCEL_RESTRAINT,
                restraintId, 0, "插件解封（" + name + "）");
        if (rc != 0) {
            throw cancelFailure(rc);
        }
        log.info("龙之谷解除封禁成功: targetCode={}, targetName={}, typeCode={}, restraintId={}",
                targetCode, name, typeCode, restraintId);
        return new CancelResult(restraintId, rc, "封禁已解除");
    }

    // ==================== 返回码映射 ====================

    /** P_AddRestraint 返回码 → 业务异常 */
    public static DnBusinessException addFailure(int returnCode) {
        return switch (returnCode) {
            case 101115 -> new DnBusinessException(10511, "账号不存在");
            case 101117 -> new DnBusinessException(10512, "角色不存在");
            case 101118 -> new DnBusinessException(10513, "角色已删除，无法封禁");
            case 101129 -> new DnBusinessException(10514, "该账号已存在同类型生效中的封禁");
            case 101130 -> new DnBusinessException(10515, "该角色已存在同类型生效中的封禁");
            case 101131 -> new DnBusinessException(10516, "封禁目标参数错误");
            case 100 -> new DnBusinessException(10517, "封禁失败：系统错误（请查看 ErrorLogs）");
            case 1 -> new DnBusinessException(10518, "封禁失败：事务状态异常，请重试");
            default -> new DnBusinessException(10519, "封禁失败（返回码 " + returnCode + "）");
        };
    }

    /** P_CancelRestraint 返回码 → 业务异常 */
    public static DnBusinessException cancelFailure(int returnCode) {
        return switch (returnCode) {
            case 101123 -> new DnBusinessException(10503, "要解除的封禁不存在");
            case 101124 -> new DnBusinessException(10504, "该封禁已被解除，请刷新后重试");
            case 100 -> new DnBusinessException(10506, "解除封禁失败：系统错误（请查看 ErrorLogs）");
            default -> new DnBusinessException(10507, "解除封禁失败（返回码 " + returnCode + "）");
        };
    }

    // ==================== 内部工具 ====================

    /** 按 targetCode 把目标名解析为 AccountID / CharacterID（只读查询，参数化） */
    private Target resolveTarget(DnDbProfile profile, int targetCode, String targetName) {
        if (targetCode == TARGET_ACCOUNT) {
            List<Map<String, Object>> rows = dbService.query(profile,
                    "SELECT TOP 1 AccountID AS targetId FROM DNMembership.dbo.Accounts WHERE AccountName = ?",
                    targetName);
            if (rows.isEmpty() || !(rows.get(0).get("targetId") instanceof Number n)) {
                throw new DnBusinessException(10501, "账号不存在: " + targetName);
            }
            return new Target(n.intValue(), null);
        }
        List<Map<String, Object>> rows = dbService.query(profile,
                "SELECT TOP 1 CharacterID AS targetId FROM DNMembership.dbo.Characters"
                        + " WHERE CharacterName = ? AND DeleteFlag = 0 ORDER BY CharacterID DESC",
                targetName);
        if (rows.isEmpty() || !(rows.get(0).get("targetId") instanceof Number n)) {
            throw new DnBusinessException(10502, "角色不存在或已删除: " + targetName);
        }
        return new Target(null, n.longValue());
    }

    private static int toIntCharacterId(Long characterId) {
        if (characterId == null || characterId > Integer.MAX_VALUE) {
            throw new DnBusinessException(10502, "角色 ID 超出过程参数范围（int）: " + characterId);
        }
        return characterId.intValue();
    }

    private static void validateTargetCode(int targetCode) {
        if (targetCode != TARGET_ACCOUNT && targetCode != TARGET_CHARACTER) {
            throw DnBusinessException.badRequest("targetCode 非法：1=账号，2=角色");
        }
    }

    private static void validateTypeCode(int typeCode) {
        if (typeCode != TYPE_LOGIN && typeCode != TYPE_CHAT && typeCode != TYPE_TRADE) {
            throw DnBusinessException.badRequest("typeCode 非法：1=登录阻断，2=聊天阻断，3=交易阻断");
        }
    }

    private static String requireTargetName(String targetName) {
        if (targetName == null || targetName.isBlank()) {
            throw DnBusinessException.badRequest("targetName 不能为空");
        }
        String name = targetName.trim();
        if (name.length() > 50) {
            throw DnBusinessException.badRequest("targetName 过长（上限 50）");
        }
        return name;
    }

    private static String typeName(Integer typeCode) {
        if (typeCode == null) {
            return "未知";
        }
        return switch (typeCode) {
            case TYPE_LOGIN -> "登录阻断";
            case TYPE_CHAT -> "聊天阻断";
            case TYPE_TRADE -> "交易阻断";
            default -> "未知(" + typeCode + ")";
        };
    }

    private static String clip(String value, int maxLength, String fallback) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty()) {
            return fallback;
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    private static String format(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp ts) {
            return ts.toLocalDateTime().format(TIME_FORMAT);
        }
        if (value instanceof LocalDateTime ldt) {
            return ldt.format(TIME_FORMAT);
        }
        return String.valueOf(value);
    }
}
