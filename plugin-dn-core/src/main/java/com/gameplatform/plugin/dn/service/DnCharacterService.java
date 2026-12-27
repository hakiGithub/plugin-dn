package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 龙之谷角色查询业务。
 * <p>
 * <ul>
 *   <li>按账号查角色：走 {@code P_GetListCharacterByAccount}（DNMembership 的影子表，含已删角色标记）；</li>
 *   <li>按名称搜索 / 角色详情：只读查询 {@code DNWorld.dbo.Characters}（权威角色主表），参数化 SQL。</li>
 * </ul>
 * 均为只读操作，不涉及数据修改。
 *
 * @author GamePlatform
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DnCharacterService {

    /** 角色主表只读列（全部取自调研 §4.3 已确认列，不含大字段/二进制列） */
    private static final String CHARACTER_COLUMNS = "CharacterID AS characterId, CharacterName AS characterName,"
            + " CharacterLevel AS characterLevel, CharacterExp AS characterExp,"
            + " JobCode AS jobCode, CharacterClassCode AS classCode,"
            + " AccountLevelCode AS accountLevelCode, AccountID AS accountId,"
            + " GuildID AS guildId, GuildName AS guildName, GuildMemberRoleCode AS guildMemberRoleCode,"
            + " Coin AS coin, WarehouseCoin AS warehouseCoin, RebirthCoin AS rebirthCoin,"
            + " Fatigue AS fatigue, WeeklyFatigue AS weeklyFatigue,"
            + " LastLoginDate AS lastLoginDate, LastMapID AS lastMapId,"
            + " PositionX AS positionX, PositionY AS positionY, PositionZ AS positionZ,"
            + " DeleteFlag AS deleteFlag, CreateDate AS createDate";

    private final DnDbService dbService;

    /**
     * 按账号查角色（{@code P_GetListCharacterByAccount}）。
     * <p>过程返回该账号在 DNMembership 影子表里的全部角色（含已删标记），
     * 再按 CharacterID 从 DNWorld.Characters 补齐等级/职业等展示字段（补齐失败不影响主列表）。
     *
     * @param accountName 账号名
     * @return 分页封装 {records,total,current,size}
     */
    public Map<String, Object> listByAccount(DnDbProfile profile, String accountName, int page, int size) {
        if (accountName == null || accountName.isBlank()) {
            throw DnBusinessException.badRequest("accountName 不能为空");
        }
        int safePage = DnPageResult.safePage(page);
        int safeSize = DnPageResult.safeSize(size);

        // @intAccountID 传 NULL → 过程走 @nvcAccountName 分支；参数是占位绑定，非拼接
        List<Map<String, Object>> rows = dbService.callProcedure(profile,
                DnDbService.PROC_LIST_CHARACTER_BY_ACCOUNT, null, accountName.trim());
        List<Map<String, Object>> records = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            if (!row.containsKey("CharacterID")) {
                // 过程无结果集时 callProcedure 会包一行 {returnCode:...}，跳过
                continue;
            }
            records.add(normalizeAccountCharacter(row));
        }
        enrichFromWorld(profile, records);

        int from = (int) Math.min((long) (safePage - 1) * safeSize, records.size());
        int to = Math.min(from + safeSize, records.size());
        return DnPageResult.of(new ArrayList<>(records.subList(from, to)), records.size(), safePage, safeSize);
    }

    /**
     * 按角色名模糊搜索（只读 DNWorld.Characters，默认排除已删除角色）。
     *
     * @param keyword 角色名关键字，可空（空则列出全部未删除角色）
     * @return 分页封装 {records,total,current,size}
     */
    public Map<String, Object> search(DnDbProfile profile, String keyword, int page, int size) {
        int safePage = DnPageResult.safePage(page);
        int safeSize = DnPageResult.safeSize(size);
        StringBuilder where = new StringBuilder(" WHERE DeleteFlag = 0");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND CharacterName LIKE ?");
            args.add("%" + keyword.trim() + "%");
        }
        long total = count(profile,
                "SELECT COUNT(*) AS total FROM DNWorld.dbo.Characters" + where, args.toArray());
        String sql = "SELECT " + CHARACTER_COLUMNS + " FROM DNWorld.dbo.Characters" + where
                + " ORDER BY CharacterLevel DESC, CharacterID DESC"
                + DnSqlSupport.pagingClause(safePage, safeSize);
        List<Map<String, Object>> records = dbService.query(profile, sql, args.toArray());
        return DnPageResult.of(records, total, safePage, safeSize);
    }

    /**
     * 角色详情（按角色名，只读 DNWorld.Characters；含已删除角色，由 deleteFlag 标示）。
     */
    public Map<String, Object> detail(DnDbProfile profile, String characterName) {
        if (characterName == null || characterName.isBlank()) {
            throw DnBusinessException.badRequest("角色名不能为空");
        }
        List<Map<String, Object>> rows = dbService.query(profile,
                "SELECT TOP 1 " + CHARACTER_COLUMNS + " FROM DNWorld.dbo.Characters"
                        + " WHERE CharacterName = ? ORDER BY CharacterID DESC",
                characterName.trim());
        if (rows.isEmpty()) {
            throw new DnBusinessException(10301, "角色不存在: " + characterName);
        }
        return rows.get(0);
    }

    // ==================== 内部工具 ====================

    /** 过程结果列 → 前端 camelCase */
    private static Map<String, Object> normalizeAccountCharacter(Map<String, Object> row) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("worldId", row.get("WorldID"));
        m.put("characterId", row.get("CharacterID"));
        m.put("characterName", row.get("CharacterName"));
        m.put("characterNameDeleteFlag", row.get("CharacterNameDeleteFlag"));
        m.put("createDate", row.get("CreateDate"));
        m.put("deleteFlag", row.get("DeleteFlag"));
        m.put("deleteDate", row.get("DeleteDate"));
        m.put("deletePrivateIp", row.get("DeletePrivateIP"));
        m.put("deletePublicIp", row.get("DeletePublicIP"));
        m.put("characterRestraintFlag", row.get("CharacterRestraintFlag"));
        m.put("accountId", row.get("AccountID"));
        m.put("jumpFlag", row.get("JumpFlag"));
        return m;
    }

    /** 从 DNWorld.Characters 补齐等级/职业等字段；失败仅告警，不影响主列表 */
    private void enrichFromWorld(DnDbProfile profile, List<Map<String, Object>> records) {
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> record : records) {
            Object id = record.get("characterId");
            if (id instanceof Number n) {
                ids.add(n.longValue());
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        try {
            StringBuilder marks = new StringBuilder();
            for (int i = 0; i < ids.size(); i++) {
                marks.append(i == 0 ? "?" : ", ?");
            }
            List<Map<String, Object>> infos = dbService.query(profile,
                    "SELECT CharacterID AS characterId, CharacterLevel AS characterLevel,"
                            + " JobCode AS jobCode, CharacterClassCode AS classCode,"
                            + " AccountLevelCode AS accountLevelCode, LastLoginDate AS lastLoginDate"
                            + " FROM DNWorld.dbo.Characters WHERE CharacterID IN (" + marks + ")",
                    ids.toArray());
            Map<Long, Map<String, Object>> byId = new LinkedHashMap<>();
            for (Map<String, Object> info : infos) {
                if (info.get("characterId") instanceof Number n) {
                    byId.put(n.longValue(), info);
                }
            }
            for (Map<String, Object> record : records) {
                if (record.get("characterId") instanceof Number n) {
                    Map<String, Object> info = byId.get(n.longValue());
                    if (info != null) {
                        record.putAll(info);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("按账号查角色后补齐 DNWorld.Characters 展示字段失败（忽略）: {}", e.getMessage());
        }
    }

    private long count(DnDbProfile profile, String sql, Object... args) {
        return DnPageResult.countValue(dbService.query(profile, sql, args));
    }
}
