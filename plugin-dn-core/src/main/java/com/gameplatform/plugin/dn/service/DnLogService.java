package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 龙之谷日志查询（DNServerLog 按日分表）。
 * <p>
 * <b>安全红线</b>：表名是 SQL 标识符，无法用 {@code ?} 绑定。这里采用「类型白名单 + 严格日期校验 +
 * 最终表名正则复核」三重校验，表名只能由常量前缀和 8 位合法日期拼出，<b>绝不拼接任何用户输入</b>。
 * 关键字只作为 {@code LogText LIKE ?} 的绑定参数。
 *
 * <p>当前仅支持 {@code type=common} → {@code CommonLogs<YYYYMMDD>}（列：LogDate、LogType、
 * ServerType、WorldID、AccountID、CharacterID、SessionID、LogText，见 P_GetPageCommonLog 定义）。
 *
 * @author GamePlatform
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DnLogService {

    /** 默认日志类型 */
    public static final String DEFAULT_TYPE = "common";

    /** 类型 → 表名前缀（白名单，常量） */
    private static final Map<String, String> TABLE_PREFIX_BY_TYPE = Map.of("common", "CommonLogs");

    private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{8}$");
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(ResolverStyle.STRICT);
    /** 最终表名复核：字母开头 + 8 位日期，绝不允许空白/引号/分号/注释符 */
    private static final Pattern SAFE_TABLE_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z0-9]*\\d{8}$");

    private final DnDbService dbService;

    /**
     * 计算并校验日志表名（不含库名）。
     *
     * @param type 日志类型，仅允许 {@code common}（null/空按 common）
     * @param date 日期 YYYYMMDD（null/空按今天）
     * @return 形如 {@code CommonLogs20261210}
     * @throws DnBusinessException 类型不在白名单、日期格式非法、日期不存在或表名复核失败
     */
    public static String resolveTableName(String type, String date) {
        String normalizedType = (type == null || type.isBlank()) ? DEFAULT_TYPE : type.trim().toLowerCase(Locale.ROOT);
        String prefix = TABLE_PREFIX_BY_TYPE.get(normalizedType);
        if (prefix == null) {
            throw DnBusinessException.badRequest("不支持的日志类型: " + type + "（仅支持 common）");
        }
        String normalizedDate = (date == null || date.isBlank())
                ? LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) : date.trim();
        if (!DATE_PATTERN.matcher(normalizedDate).matches()) {
            throw DnBusinessException.badRequest("日期格式必须为 YYYYMMDD: " + date);
        }
        try {
            LocalDate.parse(normalizedDate, DATE_FORMAT);
        } catch (DateTimeParseException e) {
            throw DnBusinessException.badRequest("日期不是合法的日历日期: " + date);
        }
        String table = prefix + normalizedDate;
        if (!SAFE_TABLE_PATTERN.matcher(table).matches()) {
            throw DnBusinessException.badRequest("日志表名未通过白名单校验");
        }
        return table;
    }

    /** 跨库全限定日志表名：{@code DNServerLog.dbo.CommonLogs<YYYYMMDD>} */
    public static String resolveLogTable(String type, String date) {
        return "DNServerLog.dbo." + resolveTableName(type, date);
    }

    /**
     * 查询某天的通用日志。
     *
     * @param date    YYYYMMDD，可空（默认今天）
     * @param type    日志类型，仅 common
     * @param keyword 关键字（对 LogText 做参数化 LIKE），可空
     * @return {records,total,current,size}；该日表不存在时返回空页
     */
    public Map<String, Object> query(DnDbProfile profile, String date, String type, String keyword,
                                     int page, int size) {
        String table = resolveLogTable(type, date);
        int safePage = DnPageResult.safePage(page);
        int safeSize = DnPageResult.safeSize(size);

        // 按日分表可能尚未创建：先 OBJECT_ID 探测（参数绑定），不存在直接返回空页
        List<Map<String, Object>> exists = dbService.query(profile, "SELECT OBJECT_ID(?) AS objectId", table);
        if (exists.isEmpty() || exists.get(0).get("objectId") == null) {
            log.info("龙之谷日志表不存在，返回空页: {}", table);
            return DnPageResult.of(List.of(), 0, safePage, safeSize);
        }

        StringBuilder where = new StringBuilder();
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" WHERE LogText LIKE ?");
            args.add("%" + keyword.trim() + "%");
        }
        List<Map<String, Object>> countRows = dbService.query(profile,
                "SELECT COUNT(*) AS total FROM " + table + where, args.toArray());
        long total = DnPageResult.countValue(countRows);

        String sql = "SELECT LogDate AS logDate, LogType AS logType, ServerType AS serverType,"
                + " WorldID AS worldId, AccountID AS accountId, CharacterID AS characterId,"
                + " SessionID AS sessionId, LogText AS logText FROM " + table + where
                + " ORDER BY LogDate DESC" + DnSqlSupport.pagingClause(safePage, safeSize);
        List<Map<String, Object>> records = dbService.query(profile, sql, args.toArray());
        return DnPageResult.of(records, total, safePage, safeSize);
    }
}
