package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 角色查询单测：按账号走过程并补齐展示字段；按名称搜索参数化分页；详情不存在抛 10301。
 */
@DisplayName("DnCharacterService 角色查询")
class DnCharacterServiceTest {

    private DnDbService db;
    private DnCharacterService service;
    private DnDbProfile profile;

    @BeforeEach
    void setUp() {
        db = mock(DnDbService.class);
        service = new DnCharacterService(db);
        profile = new DnDbProfile();
    }

    @Test
    @DisplayName("按账号查角色：调用 P_GetListCharacterByAccount(null, accountName)，并补齐 DNWorld 等级/职业")
    void listByAccountCallsProcedureAndEnriches() {
        Map<String, Object> procRow = new LinkedHashMap<>();
        procRow.put("WorldID", 1);
        procRow.put("CharacterID", 45L);
        procRow.put("CharacterName", "Hero");
        procRow.put("CharacterNameDeleteFlag", false);
        procRow.put("CreateDate", "2026-12-01");
        procRow.put("DeleteFlag", false);
        procRow.put("DeleteDate", null);
        procRow.put("CharacterRestraintFlag", false);
        procRow.put("AccountID", 7);
        procRow.put("JumpFlag", false);
        when(db.callProcedure(any(), eq(DnDbService.PROC_LIST_CHARACTER_BY_ACCOUNT), any(Object[].class)))
                .thenReturn(List.of(procRow));
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of(
                        "characterId", 45L,
                        "characterLevel", 80,
                        "jobCode", 1,
                        "classCode", 2,
                        "accountLevelCode", 0,
                        "lastLoginDate", "2026-12-25")));

        Map<String, Object> result = service.listByAccount(profile, "good_name", 1, 20);

        assertEquals(1L, result.get("total"));
        assertEquals(1, result.get("current"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> records = (List<Map<String, Object>>) result.get("records");
        assertEquals(1, records.size());
        Map<String, Object> row = records.get(0);
        assertEquals(45L, row.get("characterId"));
        assertEquals("Hero", row.get("characterName"));
        assertEquals(1, row.get("worldId"));
        assertEquals(7, row.get("accountId"));
        assertEquals(false, row.get("characterRestraintFlag"));
        assertEquals(80, row.get("characterLevel"), "应补齐 DNWorld 的等级");
        assertEquals(1, row.get("jobCode"));

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedure(eq(profile), eq(DnDbService.PROC_LIST_CHARACTER_BY_ACCOUNT), captor.capture());
        Object[] args = captor.getValue();
        assertEquals(2, args.length);
        assertEquals(null, args[0], "@intAccountID 传 NULL 走账号名分支");
        assertEquals("good_name", args[1]);

        List<Invocation> queries = Mockito.mockingDetails(db).getInvocations().stream()
                .filter(i -> "query".equals(i.getMethod().getName())).toList();
        assertEquals(1, queries.size());
        String enrichSql = queries.get(0).getArgument(1);
        assertTrue(enrichSql.contains("FROM DNWorld.dbo.Characters WHERE CharacterID IN (?)"), "实际: " + enrichSql);
        assertEquals(45L, varargs(queries.get(0))[0]);
    }

    @Test
    @DisplayName("按账号查角色：补齐失败不影响主列表")
    void listByAccountSurvivesEnrichmentFailure() {
        Map<String, Object> procRow = new LinkedHashMap<>();
        procRow.put("CharacterID", 45L);
        procRow.put("CharacterName", "Hero");
        when(db.callProcedure(any(), eq(DnDbService.PROC_LIST_CHARACTER_BY_ACCOUNT), any(Object[].class)))
                .thenReturn(List.of(procRow));
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenThrow(new IllegalStateException("DNWorld 暂时不可用"));

        Map<String, Object> result = service.listByAccount(profile, "good_name", 1, 20);
        assertEquals(1L, result.get("total"));
    }

    @Test
    @DisplayName("按名称搜索：关键字参数化、排除已删除、MSSQL 分页")
    void searchUsesParameterizedLikeAndPaging() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("total", 3L)), List.of(Map.of("characterId", 45L)));

        Map<String, Object> result = service.search(profile, "He'ro", 2, 10);

        List<Invocation> queries = Mockito.mockingDetails(db).getInvocations().stream()
                .filter(i -> "query".equals(i.getMethod().getName())).toList();
        assertEquals(2, queries.size());
        String countSql = queries.get(0).getArgument(1);
        String listSql = queries.get(1).getArgument(1);
        assertTrue(countSql.contains("WHERE DeleteFlag = 0 AND CharacterName LIKE ?"), "实际: " + countSql);
        assertFalse(countSql.contains("He'ro"), "关键字不得拼入 SQL");
        assertFalse(listSql.contains("He'ro"), "关键字不得拼入 SQL");
        assertTrue(listSql.contains("ORDER BY CharacterLevel DESC, CharacterID DESC"), "实际: " + listSql);
        assertTrue(listSql.contains("OFFSET 10 ROWS FETCH NEXT 10 ROWS ONLY"), "实际: " + listSql);
        assertEquals("%He'ro%", varargs(queries.get(0))[0]);
        assertEquals("%He'ro%", varargs(queries.get(1))[0]);
        assertEquals(3L, result.get("total"));
        assertEquals(2, result.get("current"));
        assertEquals(10, result.get("size"));
    }

    @Test
    @DisplayName("角色详情：按 CharacterName 参数化查询；查不到抛 10301")
    void detailQueriesByNameAndThrowsWhenMissing() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("characterId", 45L, "characterName", "Hero")));
        Map<String, Object> detail = service.detail(profile, "Hero");
        assertEquals(45L, detail.get("characterId"));
        List<Invocation> queries = Mockito.mockingDetails(db).getInvocations().stream()
                .filter(i -> "query".equals(i.getMethod().getName())).toList();
        String sql = queries.get(0).getArgument(1);
        assertTrue(sql.contains("WHERE CharacterName = ?"), "实际: " + sql);
        assertTrue(sql.contains("TOP 1"), "实际: " + sql);
        assertEquals("Hero", varargs(queries.get(0))[0]);

        when(db.query(any(), anyString(), any(Object[].class))).thenReturn(List.of());
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.detail(profile, "Nobody"));
        assertEquals(10301, ex.getCode());
    }

    @Test
    @DisplayName("空账号名/空角色名 → 10001，不触碰数据库")
    void rejectsBlankArguments() {
        assertThrows(DnBusinessException.class, () -> service.listByAccount(profile, " ", 1, 20));
        assertThrows(DnBusinessException.class, () -> service.detail(profile, ""));
        verifyNoInteractions(db);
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
