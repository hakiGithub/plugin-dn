package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 龙之谷邮件发送业务（{@code DNWorld.dbo.P_SendDOLISMail}）。
 * <p>
 * 只通过存储过程发信：过程内部联动写入 {@code Mails} + {@code MaterializedItems} +
 * {@code MailAttachItems} 并生成物品序列号，禁止直接 INSERT 这些表。
 *
 * <p><b>过程约束（已核对 SQL 定义）</b>：
 * <ul>
 *   <li>{@code @inyReceiverTarget=2}：按角色 ID 直接指定收件人（{@code @vchCharacterIDs}，逗号分隔，最多 500 个）；</li>
 *   <li>最多 5 组物品：{@code @intItemID1..5} + {@code @insItemCount1..5}；</li>
 *   <li>过程开头有 {@code IF @insItemCount1 <= 0 OR ... @insItemCount5 <= 0 RETURN 103407}，
 *       <b>未使用的组必须传 NULL（不是 0）</b>；数量为 0 的组在插件侧直接跳过；</li>
 *   <li>每组物品除 ID/数量外的属性列在过程内部表变量里是 NOT NULL，实测调用必须显式给默认值：
 *       耐久 0、随机种子 0、等级 0、潜力 0、灵魂绑定 1、封印次数 0、选项 0、永久 1、寿命 0、龙玉类型 0；</li>
 *   <li>{@code @intMailLifespan} 默认 43200 分钟（30 天），这里显式传 43200。</li>
 * </ul>
 *
 * @author GamePlatform
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DnMailService {

    /** 最多附件物品组数（过程硬限制） */
    public static final int MAX_ITEM_GROUPS = 5;
    /** 一次最多收件角色数（过程注释：@vchCharacterIDs 最大 500 个） */
    public static final int MAX_RECEIVERS = 500;
    /** 邮件保留分钟数：30 天 */
    public static final int MAIL_LIFESPAN_MINUTES = 43200;

    // P_SendDOLISMail 位置参数（0-based，共 74 个）
    static final int PARAM_COUNT = 74;
    static final int IDX_AUDIT_LOG_ID = 0;
    static final int IDX_SENDER_NAME = 1;
    static final int IDX_RECEIVER_TARGET = 2;
    static final int IDX_CERT_KEY = 3;
    static final int IDX_CHARACTER_IDS = 4;
    static final int IDX_CHARACTER_NAMES = 5;
    static final int IDX_SUBJECT = 6;
    static final int IDX_CONTENT = 7;
    static final int IDX_ATTACH_COIN = 8;
    static final int IDX_ITEM_GROUPS_START = 9;
    static final int ITEM_GROUP_SIZE = 12;
    static final int IDX_SEND_DATE = 69;
    static final int IDX_SCHEDULE_EXPIRE_DATE = 70;
    static final int IDX_GAMBLE_REWARD = 71;
    static final int IDX_MAIL_LIFESPAN = 72;
    static final int IDX_MAIL_TAB_CODE = 73;

    private final DnDbService dbService;

    /** 物品附件组（itemId + count；count=0 的组会被跳过） */
    public record MailItem(Integer itemId, Integer count) {
    }

    /** 发送结果 */
    public record MailSendResult(int returnCode, List<Long> characterIds, int itemGroupCount,
                                 long coin, String message) {
    }

    /**
     * 发送系统邮件（金币 + 最多 5 组物品）。
     *
     * @param characterIds 目标角色 ID（可重复，自动去重；1~500 个）
     * @param coin         附件金币（>= 0；与物品不能同时为空）
     * @param items        附件物品（最多 5 组有效物品；count=0 的组跳过）
     * @param subject      邮件标题（可空，默认「GM 邮件」，截断到 50 字符）
     * @param content      邮件正文（可空，默认「请查收」，截断到 300 字符）
     * @param senderName   发件人显示名（可空，默认「GM」，截断到 50 字符）
     */
    public MailSendResult send(DnDbProfile profile, List<Long> characterIds, long coin,
                               List<MailItem> items, String subject, String content, String senderName) {
        List<Long> targets = normalizeCharacterIds(characterIds);
        List<MailItem> groups = normalizeItems(items);
        if (coin < 0) {
            throw DnBusinessException.badRequest("金币数量不能为负数");
        }
        if (coin == 0 && groups.isEmpty()) {
            throw DnBusinessException.badRequest("金币与物品不能同时为空，至少填写一项");
        }
        String safeSubject = clip(subject, 50, "GM 邮件");
        String safeContent = clip(content, 300, "请查收");
        String safeSender = clip(senderName, 50, "GM");

        // 发前校验：所有目标角色都必须存在且未删除
        requireCharactersExist(profile, targets);

        Object[] params = buildMailParams(targets, coin, groups, safeSubject, safeContent, safeSender);
        int rc = dbService.callProcedureForReturnCode(profile, DnDbService.PROC_SEND_MAIL, params);
        if (rc != 0) {
            throw sendFailure(rc);
        }
        log.info("龙之谷邮件发送成功: receivers={}, coin={}, itemGroups={}",
                targets.size(), coin, groups.size());
        return new MailSendResult(0, targets, groups.size(), coin, "邮件已发送");
    }

    // ==================== 参数装配（包可见，便于单测） ====================

    /**
     * 按 {@code P_SendDOLISMail} 的 74 个位置参数装配入参数组。
     * 未使用的位置全部显式传 null；未使用的物品组 count 为 null（绝不能传 0，否则过程返回 103407）。
     */
    static Object[] buildMailParams(List<Long> targets, long coin, List<MailItem> groups,
                                    String subject, String content, String sender) {
        Object[] params = new Object[PARAM_COUNT];
        Arrays.fill(params, null);
        params[IDX_AUDIT_LOG_ID] = 0;
        params[IDX_SENDER_NAME] = sender;
        params[IDX_RECEIVER_TARGET] = 2;
        params[IDX_CERT_KEY] = null;
        params[IDX_CHARACTER_IDS] = targets.stream().map(String::valueOf).collect(Collectors.joining(","));
        params[IDX_CHARACTER_NAMES] = null;
        params[IDX_SUBJECT] = subject;
        params[IDX_CONTENT] = content;
        params[IDX_ATTACH_COIN] = coin;

        for (int i = 0; i < groups.size(); i++) {
            MailItem item = groups.get(i);
            int base = IDX_ITEM_GROUPS_START + i * ITEM_GROUP_SIZE;
            params[base] = item.itemId();                 // @intItemIDn
            params[base + 1] = item.count();              // @insItemCountn
            params[base + 2] = 0;                         // @insItemDurabilityn
            params[base + 3] = 0;                         // @intRandomSeedn
            params[base + 4] = 0;                         // @inyItemLeveln
            params[base + 5] = 0;                         // @inyItemPotentialn
            params[base + 6] = Boolean.TRUE;              // @bitSoulBoundFlagn（实测默认 1）
            params[base + 7] = 0;                         // @inySealCountn
            params[base + 8] = 0;                         // @inyItemOptionn
            params[base + 9] = Boolean.TRUE;              // @bitEternityFlagn（实测默认 1）
            params[base + 10] = 0;                        // @intItemLifespann
            params[base + 11] = 0;                        // @inyDragonJewelTypen
        }

        params[IDX_SEND_DATE] = null;                     // 立即发送（过程内部 GETDATE()）
        params[IDX_SCHEDULE_EXPIRE_DATE] = null;
        params[IDX_GAMBLE_REWARD] = null;
        params[IDX_MAIL_LIFESPAN] = MAIL_LIFESPAN_MINUTES;
        params[IDX_MAIL_TAB_CODE] = null;
        return params;
    }

    // ==================== 校验 ====================

    private static List<Long> normalizeCharacterIds(List<Long> characterIds) {
        LinkedHashSet<Long> unique = new LinkedHashSet<>();
        if (characterIds != null) {
            for (Long id : characterIds) {
                if (id == null || id <= 0) {
                    throw DnBusinessException.badRequest("角色 ID 非法: " + id);
                }
                unique.add(id);
            }
        }
        if (unique.isEmpty()) {
            throw DnBusinessException.badRequest("至少指定一个目标角色");
        }
        if (unique.size() > MAX_RECEIVERS) {
            throw DnBusinessException.badRequest("一次最多发送 " + MAX_RECEIVERS + " 个角色");
        }
        return new ArrayList<>(unique);
    }

    /** 跳过 count=0 的组，校验剩余组数与字段；有效组最多 5 组 */
    static List<MailItem> normalizeItems(List<MailItem> items) {
        List<MailItem> groups = new ArrayList<>();
        if (items != null) {
            for (MailItem item : items) {
                if (item == null) {
                    continue;
                }
                int count = item.count() == null ? 0 : item.count();
                if (count == 0) {
                    continue; // 契约：数量为 0 的组跳过（传 0 给过程会返回 103407）
                }
                if (count < 0) {
                    throw DnBusinessException.badRequest("物品数量不能为负数");
                }
                if (item.itemId() == null || item.itemId() <= 0) {
                    throw DnBusinessException.badRequest("物品 ID 非法: " + item.itemId());
                }
                if (count > Short.MAX_VALUE) {
                    throw DnBusinessException.badRequest("物品数量超过上限 " + Short.MAX_VALUE);
                }
                groups.add(new MailItem(item.itemId(), count));
            }
        }
        if (groups.size() > MAX_ITEM_GROUPS) {
            throw DnBusinessException.badRequest("最多只能添加 " + MAX_ITEM_GROUPS + " 组物品附件");
        }
        return groups;
    }

    private void requireCharactersExist(DnDbProfile profile, List<Long> targets) {
        StringBuilder marks = new StringBuilder();
        for (int i = 0; i < targets.size(); i++) {
            marks.append(i == 0 ? "?" : ", ?");
        }
        List<Map<String, Object>> rows = dbService.query(profile,
                "SELECT CharacterID AS characterId FROM DNWorld.dbo.Characters"
                        + " WHERE CharacterID IN (" + marks + ") AND DeleteFlag = 0",
                targets.toArray());
        Set<Long> found = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            Object value = row.get("characterId");
            if (value instanceof Number n) {
                found.add(n.longValue());
            }
        }
        List<Long> missing = targets.stream().filter(id -> !found.contains(id)).toList();
        if (!missing.isEmpty()) {
            throw new DnBusinessException(10401, "目标角色不存在或已删除: " + missing);
        }
    }

    private static String clip(String value, int maxLength, String fallback) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty()) {
            return fallback;
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    /** 发送返回码 → 业务异常（返回码含义见过程头部注释） */
    public static DnBusinessException sendFailure(int returnCode) {
        return switch (returnCode) {
            case 103102 -> new DnBusinessException(10402, "目标角色不存在");
            case 103193 -> new DnBusinessException(10403, "认证键无效（@vchCertKey 仅目标模式 1 使用）");
            case 103214 -> new DnBusinessException(10404, "目标角色信息不存在");
            case 103407 -> new DnBusinessException(10405, "物品数量必须大于 0（过程拒绝 0 数量附件）");
            case 100 -> new DnBusinessException(10406, "发送邮件失败：系统错误（请查看 ErrorLogs）");
            case 1 -> new DnBusinessException(10407, "发送邮件失败：事务状态异常，请重试");
            default -> new DnBusinessException(10408, "发送邮件失败（返回码 " + returnCode + "）");
        };
    }
}
