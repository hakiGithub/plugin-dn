package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 日志查询单测：动态表名白名单 + 日期校验 + 关键字参数化。
 */
@DisplayName("DnLogService 日志查询")
class DnLogServiceTest {

    private DnDbService db;
    private DnLogService service;
    private DnDbProfile profile;

    @BeforeEach
    void setUp() {
        db = mock(DnDbService.class);
        service = new DnLogService(db);
        profile = new DnDbProfile();
    }

    // ==================== 表名白名单 / 日期校验 ====================

    @Test
    @DisplayName("合法类型 + 8 位日期 → CommonLogs<YYYYMMDD>（跨库全限定）")
    void resolvesValidLogTable() {
        assertEquals("CommonLogs20261210", DnLogService.resolveTableName("common", "20261210"));
        assertEquals("CommonLogs20261210", DnLogService.resolveTableName(null, "20261210"));
        assertEquals("CommonLogs20261210", DnLogService.resolveTableName(" COMMON ", "20261210"));
        assertEquals("DNServerLog.dbo.CommonLogs20261210", DnLogService.resolveLogTable("common", "20261210"));
        assertTrue(DnLogService.resolveTableName(null, null).matches("^CommonLogs\\d{8}$"),
                "date 缺省应为今天");
    }

    @Test
    @DisplayName("日期必须是合法的 YYYYMMDD；任何注入/畸形日期都拒绝")
    void rejectsInvalidDates() {
        List<String> badDates = List.of(
                "2026-12-10", "2026121", "202612100", "20261301", "20260230",
                "20261210;DROP TABLE x", "20261210 OR 1=1", "CommonLogs20261210",
                "2026121a", "20261210--", "20261210/*x*/");
        for (String date : badDates) {
            DnBusinessException ex = assertThrows(DnBusinessException.class,
                    () -> DnLogService.resolveTableName("common", date), "应拒绝日期: " + date);
            assertEquals(10001, ex.getCode(), "日期非法应抛参数错误: " + date);
        }
    }

    @Test
    @DisplayName("日志类型不在白名单时拒绝（不能借 type 改表）")
    void rejectsUnknownTypes() {
        for (String type : List.of("ping", "CommonLogs", "common; DROP TABLE x", "../common", "sys.objects")) {
            DnBusinessException ex = assertThrows(DnBusinessException.class,
                    () -> DnLogService.resolveTableName(type, "20261210"), "应拒绝类型: " + type);
            assertEquals(10001, ex.getCode());
        }
    }

    @Test
    @DisplayName("日期非法时 query 在访问数据库前就失败")
    void queryRejectsBadDateBeforeDatabase() {
        assertThrows(DnBusinessException.class,
                () -> service.query(profile, "20261210; DROP TABLE Accounts", "common", null, 1, 20));
        verifyNoInteractions(db);
    }

    // ==================== 参数化查询 ====================

    @Test
    @DisplayName("关键字只进绑定参数；SQL 只含校验后的表名；分页用 OFFSET..FETCH")
    void queryBindsKeywordAndUsesValidatedTable() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("objectId", 123)),
                        List.of(Map.of("total", 5L)),
                        List.of(Map.of("logText", "hello")));

        Map<String, Object> result = service.query(profile, "20261210", "common", "hello' OR 1=1 --", 2, 10);

        List<Invocation> queries = queryInvocations(db);
        assertEquals(3, queries.size(), "OBJECT_ID 探测 + COUNT + 分页查询");
        String existsSql = queries.get(0).getArgument(1);
        String countSql = queries.get(1).getArgument(1);
        String listSql = queries.get(2).getArgument(1);

        assertEquals("SELECT OBJECT_ID(?) AS objectId", existsSql);
        assertEquals("DNServerLog.dbo.CommonLogs20261210", varargs(queries.get(0))[0]);
        assertTrue(countSql.contains("FROM DNServerLog.dbo.CommonLogs20261210 WHERE LogText LIKE ?"),
                "实际: " + countSql);
        assertTrue(listSql.contains("ORDER BY LogDate DESC"), "实际: " + listSql);
        assertTrue(listSql.contains("OFFSET 10 ROWS FETCH NEXT 10 ROWS ONLY"), "实际: " + listSql);
        assertFalse(listSql.toUpperCase().contains(" LIMIT "), "不得出现 MySQL 的 LIMIT");

        for (Invocation query : queries) {
            String sql = query.getArgument(1);
            assertFalse(sql.contains("hello'"), "关键字绝不能拼进 SQL: " + sql);
            assertFalse(sql.contains("DROP"), "SQL 不得包含用户注入片段: " + sql);
        }
        assertEquals("%hello' OR 1=1 --%", varargs(queries.get(1))[0]);
        assertEquals("%hello' OR 1=1 --%", varargs(queries.get(2))[0]);

        assertEquals(5L, result.get("total"));
        assertEquals(2, result.get("current"));
        assertEquals(10, result.get("size"));
        assertEquals(1, ((List<?>) result.get("records")).size());
    }

    @Test
    @DisplayName("按日表不存在时返回空页，不报错")
    void queryReturnsEmptyPageWhenDailyTableMissing() {
        when(db.query(any(), anyString(), any(Object[].class))).thenReturn(List.of());

        Map<String, Object> result = service.query(profile, "20261210", "common", null, 1, 20);

        assertEquals(1, queryInvocations(db).size(), "探测不存在后不再 COUNT/查询");
        assertEquals(0L, result.get("total"));
        assertTrue(((List<?>) result.get("records")).isEmpty());
        assertEquals(1, result.get("current"));
        assertEquals(20, result.get("size"));
    }

    private static List<Invocation> queryInvocations(DnDbService db) {
        return Mockito.mockingDetails(db).getInvocations().stream()
                .filter(i -> "query".equals(i.getMethod().getName()))
                .toList();
    }

    private static Object[] varargs(Invocation invocation) {
        Object[] args = invocation.getArguments();
        if (args.length == 3 && args[2] instanceof Object[] array) {
            return array;
        }
        Object[] rest = new Object[Math.max(0, args.length - 2)];
        System.arraycopy(args, 2, rest, 0, rest.length);
        return rest;
    }
}
