package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 点券单测：P_GetCashBalance 的 OUTPUT 参数、P_ModCashBalance 绝对值、返回码映射。
 */
@DisplayName("DnCashService 点券")
class DnCashServiceTest {

    private DnDbService db;
    private DnCashService service;
    private DnDbProfile profile;

    @BeforeEach
    void setUp() {
        db = mock(DnDbService.class);
        service = new DnCashService(db);
        profile = new DnDbProfile();
    }

    @Test
    @DisplayName("查余额：调用 P_GetCashBalance 的第 3 个 OUTPUT 参数并读取余额")
    void getBalanceReadsOutputParameter() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("accountId", 7)));
        when(db.callProcedureWithIntOutput(any(), eq(DnDbService.PROC_GET_CASH_BALANCE), eq(3),
                any(Object[].class)))
                .thenReturn(new DnDbService.ProcedureOutput(0, 9999999));

        int balance = service.getBalance(profile, "good_name");

        assertEquals(9999999, balance);
        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedureWithIntOutput(eq(profile), eq(DnDbService.PROC_GET_CASH_BALANCE), eq(3),
                captor.capture());
        Object[] params = captor.getValue();
        assertEquals(3, params.length, "过程共 3 个参数（账号 ID、账号名、OUTPUT 占位）");
        assertEquals(7, params[0], "@intAccountID 传已确认存在的 AccountID");
        assertEquals("good_name", params[1]);
        assertEquals(null, params[2], "OUTPUT 位置传 null 占位");
    }

    @Test
    @DisplayName("查余额：OUTPUT 为 NULL 按 0 处理；非 0 返回码抛 10601")
    void getBalanceHandlesNullOutputAndFailure() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("accountId", 7)));
        when(db.callProcedureWithIntOutput(any(), eq(DnDbService.PROC_GET_CASH_BALANCE), eq(3),
                any(Object[].class)))
                .thenReturn(new DnDbService.ProcedureOutput(0, null),
                        new DnDbService.ProcedureOutput(100, null));

        assertEquals(0, service.getBalance(profile, "good_name"));
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.getBalance(profile, "good_name"));
        assertEquals(10601, ex.getCode());
    }

    @Test
    @DisplayName("查余额：账号不存在 → 10606，不调用过程")
    void getBalanceRejectsMissingAccount() {
        when(db.query(any(), anyString(), any(Object[].class))).thenReturn(List.of());
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.getBalance(profile, "good_name"));
        assertEquals(10606, ex.getCode());
    }

    @Test
    @DisplayName("设点券：P_ModCashBalance(账号名, 绝对值)；返回码 101197/101199 映射业务码")
    void setBalanceCallsModProcedureAndMapsCodes() {
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_MOD_CASH_BALANCE), any(Object[].class)))
                .thenReturn(0, 101197, 101199);

        assertEquals(500, service.setBalance(profile, "good_name", 500));
        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedureForReturnCode(eq(profile), eq(DnDbService.PROC_MOD_CASH_BALANCE), captor.capture());
        assertEquals(Arrays.asList("good_name", 500), Arrays.asList(captor.getValue()));

        DnBusinessException missing = assertThrows(DnBusinessException.class,
                () -> service.setBalance(profile, "good_name", 500));
        assertEquals(10602, missing.getCode());
        DnBusinessException conflict = assertThrows(DnBusinessException.class,
                () -> service.setBalance(profile, "good_name", 500));
        assertEquals(10603, conflict.getCode());
    }

    @Test
    @DisplayName("参数校验：非法账号名 / 负余额在调用数据库前拒绝")
    void validatesBeforeDatabase() {
        assertThrows(DnBusinessException.class, () -> service.getBalance(profile, "bad-name"));
        assertThrows(DnBusinessException.class, () -> service.setBalance(profile, "bad-name", 1));
        DnBusinessException negative = assertThrows(DnBusinessException.class,
                () -> service.setBalance(profile, "good_name", -1));
        assertEquals(10001, negative.getCode());
        verifyNoInteractions(db);
    }
}
