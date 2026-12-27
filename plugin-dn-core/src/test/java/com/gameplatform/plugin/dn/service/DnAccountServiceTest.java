package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 账号业务单测：分页/参数化、注册返回码映射、明文密码直传、改密、解封。
 */
@DisplayName("DnAccountService 账号业务")
class DnAccountServiceTest {

    private DnDbService db;
    private DnAccountService service;
    private DnDbProfile profile;

    @BeforeEach
    void setUp() {
        db = mock(DnDbService.class);
        service = new DnAccountService(db);
        profile = new DnDbProfile();
    }

    // ==================== 分页 / 参数化 ====================

    @Test
    @DisplayName("列表：关键字只进绑定参数，分页用 MSSQL OFFSET..FETCH，返回 records/total/current/size")
    void listBindsKeywordAndUsesMssqlPaging() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("total", 42L)), List.of(Map.of("accountId", 1)));

        Map<String, Object> result = service.list(profile, "ab' OR 1=1 --", 2, 10);

        List<Invocation> queries = queryInvocations(db);
        assertEquals(2, queries.size(), "先 COUNT 再分页查询");
        String countSql = queries.get(0).getArgument(1);
        String listSql = queries.get(1).getArgument(1);
        assertTrue(countSql.contains("WHERE AccountName LIKE ?"), "实际: " + countSql);
        assertTrue(listSql.contains("ORDER BY AccountID DESC"), "必须有 ORDER BY 才能 OFFSET..FETCH");
        assertTrue(listSql.contains("OFFSET 10 ROWS FETCH NEXT 10 ROWS ONLY"), "实际: " + listSql);
        assertFalse(listSql.toUpperCase().contains(" LIMIT "), "不得出现 MySQL 的 LIMIT");
        assertFalse(countSql.contains("ab'"), "用户输入绝不能出现在 SQL 文本里");
        assertFalse(listSql.contains("ab'"), "用户输入绝不能出现在 SQL 文本里");

        Object[] countArgs = varargs(queries.get(0));
        Object[] listArgs = varargs(queries.get(1));
        assertEquals("%ab' OR 1=1 --%", countArgs[0]);
        assertEquals("%ab' OR 1=1 --%", listArgs[0]);

        assertEquals(42L, result.get("total"));
        assertEquals(2, result.get("current"));
        assertEquals(10, result.get("size"));
        assertEquals(1, ((List<?>) result.get("records")).size());
    }

    @Test
    @DisplayName("列表：关键字为空时不加 WHERE，并对非法 page/size 兜底")
    void listWithoutKeywordClampsPaging() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("total", 0)), List.of());

        Map<String, Object> result = service.list(profile, "   ", 0, 0);

        List<Invocation> queries = queryInvocations(db);
        String countSql = queries.get(0).getArgument(1);
        String listSql = queries.get(1).getArgument(1);
        assertFalse(countSql.contains("WHERE"), "无关键字不应带 WHERE");
        assertTrue(listSql.contains("OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY"), "实际: " + listSql);
        assertEquals(1, result.get("current"));
        assertEquals(20, result.get("size"));
        assertEquals(0, varargs(queries.get(1)).length);
    }

    // ==================== 注册 ====================

    @Test
    @DisplayName("注册返回码 1/2/3 映射为 10101/10102/10103，0 为成功")
    void registerMapsReturnCodes() {
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_CREATE_ACCOUNT), any(Object[].class)))
                .thenReturn(1, 2, 3, 0);

        DnBusinessException exists = assertThrows(DnBusinessException.class,
                () -> service.register(profile, "good_name", "secret123"));
        assertEquals(10101, exists.getCode());
        assertEquals("账号已存在", exists.getMessage());

        DnBusinessException length = assertThrows(DnBusinessException.class,
                () -> service.register(profile, "good_name", "secret123"));
        assertEquals(10102, length.getCode());

        DnBusinessException other = assertThrows(DnBusinessException.class,
                () -> service.register(profile, "good_name", "secret123"));
        assertEquals(10103, other.getCode());

        assertDoesNotThrow(() -> service.register(profile, "good_name", "secret123"));
    }

    @Test
    @DisplayName("注册：传给过程的是明文密码而不是 MD5（过程内部自己哈希）")
    void registerPassesPlaintextPasswordNotMd5() {
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_CREATE_ACCOUNT), any(Object[].class)))
                .thenReturn(0);

        service.register(profile, "good_name", "secret123");

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedureForReturnCode(eq(profile), eq(DnDbService.PROC_CREATE_ACCOUNT), captor.capture());
        Object[] args = captor.getValue();
        assertEquals("good_name", args[0]);
        assertEquals("secret123", args[1]);
        assertNotEquals(DnSqlSupport.md5Upper("secret123"), args[1], "预哈希会造成双重哈希");
    }

    @Test
    @DisplayName("注册：非法账号名/密码在调用数据库前拦截")
    void registerValidatesBeforeCallingDatabase() {
        DnBusinessException badName = assertThrows(DnBusinessException.class,
                () -> service.register(profile, "abc", "secret123"));
        assertEquals(10001, badName.getCode());
        DnBusinessException badPassword = assertThrows(DnBusinessException.class,
                () -> service.register(profile, "good_name", "123"));
        assertEquals(10001, badPassword.getCode());
        DnBusinessException chinesePassword = assertThrows(DnBusinessException.class,
                () -> service.register(profile, "good_name", "密码密码密码"));
        assertEquals(10001, chinesePassword.getCode());
        verifyNoInteractions(db);
    }

    // ==================== 改密 ====================

    @Test
    @DisplayName("改密：走 __NX__ModPassword，返回码 1/2 映射 10201/10202")
    void resetPasswordMapsReturnCodesAndPassesPlaintext() {
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_MOD_PASSWORD), any(Object[].class)))
                .thenReturn(1, 2, 0);

        DnBusinessException notExist = assertThrows(DnBusinessException.class,
                () -> service.resetPassword(profile, "good_name", "newpass123"));
        assertEquals(10201, notExist.getCode());
        DnBusinessException failed = assertThrows(DnBusinessException.class,
                () -> service.resetPassword(profile, "good_name", "newpass123"));
        assertEquals(10202, failed.getCode());
        assertDoesNotThrow(() -> service.resetPassword(profile, "good_name", "newpass123"));

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db, times(3)).callProcedureForReturnCode(eq(profile), eq(DnDbService.PROC_MOD_PASSWORD),
                captor.capture());
        Object[] last = captor.getAllValues().get(2);
        assertEquals("good_name", last[0]);
        assertEquals("newpass123", last[1]);
        assertNotEquals(DnSqlSupport.md5Upper("newpass123"), last[1]);
    }

    // ==================== 解封 ====================

    @Test
    @DisplayName("解封：查出账号下生效封禁并逐条 P_CancelRestraint")
    void unlockCancelsAllActiveRestraints() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("accountId", 7)),
                        List.of(Map.of("restraintId", 11), Map.of("restraintId", 12)));
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_CANCEL_RESTRAINT), any(Object[].class)))
                .thenReturn(0);

        int cancelled = service.unlock(profile, "good_name");

        assertEquals(2, cancelled);
        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db, times(2)).callProcedureForReturnCode(eq(profile), eq(DnDbService.PROC_CANCEL_RESTRAINT),
                captor.capture());
        List<Object[]> calls = captor.getAllValues();
        assertEquals(11, calls.get(0)[0]);
        assertEquals(0, calls.get(0)[1]);
        assertEquals(12, calls.get(1)[0]);

        List<Invocation> queries = queryInvocations(db);
        assertEquals(2, queries.size());
        String listSql = queries.get(1).getArgument(1);
        assertTrue(listSql.contains("CancelFlag = 0"), "只取消未取消的封禁");
        assertTrue(listSql.contains("GETDATE() BETWEEN StartDate AND EndDate"), "只取消生效中的封禁");
        assertEquals(7, varargs(queries.get(1))[0]);
    }

    @Test
    @DisplayName("解封：账号不存在时抛 10301，不调用过程")
    void unlockThrowsWhenAccountMissing() {
        when(db.query(any(), anyString(), any(Object[].class))).thenReturn(List.of());
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.unlock(profile, "good_name"));
        assertEquals(10301, ex.getCode());
        verify(db, never()).callProcedureForReturnCode(any(), anyString(), any(Object[].class));
    }

    private static List<Invocation> queryInvocations(DnDbService db) {
        return Mockito.mockingDetails(db).getInvocations().stream()
                .filter(i -> "query".equals(i.getMethod().getName()))
                .toList();
    }

    /** Mockito 对 varargs 的展开方式不稳定：数组实参保持为数组，单值/空值可能被展开或省略 */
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
