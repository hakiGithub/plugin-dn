package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 封禁单测：target/type 校验、P_AddRestraint 11 参数（第 11 个 OUTPUT）、取消按名字定位 RestraintID、列表归一化。
 */
@DisplayName("DnRestraintService 封禁")
class DnRestraintServiceTest {

    private DnDbService db;
    private DnRestraintService service;
    private DnDbProfile profile;

    @BeforeEach
    void setUp() {
        db = mock(DnDbService.class);
        service = new DnRestraintService(db);
        profile = new DnDbProfile();
    }

    @Test
    @DisplayName("新增账号封禁：解析 AccountID，11 个参数按过程定义，第 11 个为 OUTPUT 并回填 RestraintID")
    void addAccountRestraintUsesOutputParameter() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("targetId", 7)));
        when(db.callProcedureWithIntOutput(any(), eq(DnDbService.PROC_ADD_RESTRAINT), eq(11),
                any(Object[].class)))
                .thenReturn(new DnDbService.ProcedureOutput(0, 55));

        DnRestraintService.AddResult result = service.add(profile, "good_name", 1, 1, "使用外挂", 3);

        assertEquals(55, result.restraintId());
        assertEquals(0, result.returnCode());
        assertEquals("封禁已生效", result.message());
        LocalDateTime start = LocalDateTime.parse(result.startDate().replace(' ', 'T'));
        LocalDateTime end = LocalDateTime.parse(result.endDate().replace(' ', 'T'));
        assertEquals(3, Duration.between(start, end).toDays(), "duration 单位为天");

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedureWithIntOutput(eq(profile), eq(DnDbService.PROC_ADD_RESTRAINT), eq(11),
                captor.capture());
        Object[] p = captor.getValue();
        assertEquals(11, p.length);
        assertEquals((byte) 1, p[0], "@inyRestraintTargetCode=1 账号");
        assertEquals(7, p[1], "@intAccountID");
        assertNull(p[2], "@inbCharacterID 账号目标必须为 null");
        assertEquals(0, p[3], "@intRestraintReasonID（字典为空，固定 0）");
        assertEquals((byte) 1, p[4], "@inyRestraintTypeCode=1 登录阻断");
        assertEquals(0, p[5], "@intAdminID 服务直接封禁传 0");
        assertEquals("使用外挂", p[6], "@nvcMemo");
        assertEquals("使用外挂", p[7], "@nvcRestraintMessage");
        assertTrue(p[8] instanceof Timestamp);
        assertTrue(p[9] instanceof Timestamp);
        assertNull(p[10], "OUTPUT 占位");
    }

    @Test
    @DisplayName("新增角色封禁：解析 CharacterID，AccountID 传 null；duration=0 表示永久（EndDate 封顶 smalldatetime）")
    void addCharacterRestraintWithPermanentDuration() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("targetId", 12345L)));
        when(db.callProcedureWithIntOutput(any(), eq(DnDbService.PROC_ADD_RESTRAINT), eq(11),
                any(Object[].class)))
                .thenReturn(new DnDbService.ProcedureOutput(0, 66));

        DnRestraintService.AddResult result = service.add(profile, "Hero", 2, 2, null, 0);

        assertEquals(66, result.restraintId());
        assertTrue(result.endDate().startsWith("2079-06-06"), "永久封禁 EndDate 取 smalldatetime 上限，实际: " + result.endDate());
        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedureWithIntOutput(eq(profile), eq(DnDbService.PROC_ADD_RESTRAINT), eq(11),
                captor.capture());
        Object[] p = captor.getValue();
        assertEquals((byte) 2, p[0]);
        assertNull(p[1]);
        assertEquals(12345L, p[2]);
        assertEquals((byte) 2, p[4], "聊天阻断");
        assertEquals("管理员操作", p[6], "reason 为空用默认文本");
    }

    @Test
    @DisplayName("新增封禁返回码映射：101115/101117/101118/101129/101130/101131")
    void mapsAddReturnCodes() {
        assertEquals(10511, DnRestraintService.addFailure(101115).getCode());
        assertEquals(10512, DnRestraintService.addFailure(101117).getCode());
        assertEquals(10513, DnRestraintService.addFailure(101118).getCode());
        assertEquals(10514, DnRestraintService.addFailure(101129).getCode());
        assertEquals(10515, DnRestraintService.addFailure(101130).getCode());
        assertEquals(10516, DnRestraintService.addFailure(101131).getCode());

        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("targetId", 7)));
        when(db.callProcedureWithIntOutput(any(), eq(DnDbService.PROC_ADD_RESTRAINT), eq(11),
                any(Object[].class)))
                .thenReturn(new DnDbService.ProcedureOutput(101129, null));
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.add(profile, "good_name", 1, 1, "x", null));
        assertEquals(10514, ex.getCode());
        assertTrue(ex.getMessage().contains("同类型"), "实际: " + ex.getMessage());
    }

    @Test
    @DisplayName("取消封禁：按 targetName+targetCode+typeCode 查出生效 RestraintID 后调用 P_CancelRestraint")
    void cancelFindsRestraintIdThenCallsProcedure() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("targetId", 7)), List.of(Map.of("restraintId", 55)));
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_CANCEL_RESTRAINT), any(Object[].class)))
                .thenReturn(0);

        DnRestraintService.CancelResult result = service.cancel(profile, "good_name", 1, 1);

        assertEquals(55, result.restraintId());
        assertEquals("封禁已解除", result.message());

        List<Invocation> queries = Mockito.mockingDetails(db).getInvocations().stream()
                .filter(i -> "query".equals(i.getMethod().getName())).toList();
        assertEquals(2, queries.size());
        String findSql = queries.get(1).getArgument(1);
        assertTrue(findSql.contains("FROM DNMembership.dbo.Restraints"), "实际: " + findSql);
        assertTrue(findSql.contains("RestraintTargetCode = ?"), "实际: " + findSql);
        assertTrue(findSql.contains("RestraintTypeCode = ?"), "实际: " + findSql);
        assertTrue(findSql.contains("CancelFlag = 0"), "实际: " + findSql);
        assertTrue(findSql.contains("AccountID = ?"), "账号目标按 AccountID 定位");
        Object[] findArgs = varargs(queries.get(1));
        assertEquals(1, ((Number) findArgs[0]).intValue());
        assertEquals(1, ((Number) findArgs[1]).intValue());
        assertEquals(7, ((Number) findArgs[2]).intValue());

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedureForReturnCode(eq(profile), eq(DnDbService.PROC_CANCEL_RESTRAINT), captor.capture());
        Object[] p = captor.getValue();
        assertEquals(55, p[0], "@intRestraintID");
        assertEquals(0, p[1], "@intAdminID");
        assertTrue(((String) p[2]).contains("插件解封"));
    }

    @Test
    @DisplayName("取消封禁：没有生效记录 → 10505，不调用过程")
    void cancelThrowsWhenNoActiveRestraint() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("targetId", 7)), List.of());

        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.cancel(profile, "good_name", 1, 1));
        assertEquals(10505, ex.getCode());
        verify(db, never()).callProcedureForReturnCode(any(), anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("列表：账号目标走 P_GetListRestraintForAccount，并把过程列名归一化为 camelCase")
    void listNormalizesProcedureRows() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("targetId", 7)));
        Timestamp start = Timestamp.valueOf(LocalDateTime.of(2026, 12, 26, 10, 0));
        Timestamp end = Timestamp.valueOf(LocalDateTime.of(2027, 1, 2, 10, 0));
        when(db.callProcedure(any(), eq(DnDbService.PROC_LIST_RESTRAINT_FOR_ACCOUNT), any(Object[].class)))
                .thenReturn(List.of(Map.of(
                        "RestraintTypeCode", 1,
                        "RestraintReasonID", 0,
                        "RestraintMessage", "使用外挂",
                        "StartDate", start,
                        "EndDate", end)));

        List<Map<String, Object>> rows = service.list(profile, 1, "good_name");

        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals(1, row.get("typeCode"));
        assertEquals("登录阻断", row.get("typeName"));
        assertEquals(0, row.get("reasonId"));
        assertEquals("使用外挂", row.get("message"));
        assertEquals("2026-12-26 10:00:00", row.get("startDate"));
        assertEquals("2027-01-02 10:00:00", row.get("endDate"));
        assertEquals(1, row.get("targetCode"));
        assertEquals("good_name", row.get("targetName"));
    }

    @Test
    @DisplayName("列表：角色目标走 P_GetListRestraintForCharacter（int 参数）；无记录时返回空列表")
    void listCharacterUsesCharacterProcedure() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("targetId", 12345L)));
        when(db.callProcedure(any(), eq(DnDbService.PROC_LIST_RESTRAINT_FOR_CHARACTER), any(Object[].class)))
                .thenReturn(List.of());

        assertTrue(service.list(profile, 2, "Hero").isEmpty());
        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedure(eq(profile), eq(DnDbService.PROC_LIST_RESTRAINT_FOR_CHARACTER), captor.capture());
        assertEquals(12345, captor.getValue()[0]);
    }

    @Test
    @DisplayName("targetCode/typeCode/duration 非法 → 10001，不触碰数据库")
    void rejectsInvalidCodesAndDuration() {
        assertThrows(DnBusinessException.class, () -> service.add(profile, "good_name", 3, 1, "x", 1));
        assertThrows(DnBusinessException.class, () -> service.add(profile, "good_name", 1, 4, "x", 1));
        assertThrows(DnBusinessException.class, () -> service.add(profile, "good_name", 1, 1, "x", -1));
        assertThrows(DnBusinessException.class, () -> service.list(profile, 1, "  "));
        assertThrows(DnBusinessException.class, () -> service.cancel(profile, "good_name", 0, 1));
        verify(db, never()).query(any(), anyString(), any(Object[].class));
        verify(db, never()).callProcedureWithIntOutput(any(), anyString(), anyInt(), any(Object[].class));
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
