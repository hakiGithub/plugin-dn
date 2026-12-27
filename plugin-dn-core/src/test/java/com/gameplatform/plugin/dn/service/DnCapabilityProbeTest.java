package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 能力探测（sys.objects）与降级语义单测。
 */
@DisplayName("DnCapabilityProbe 能力探测")
class DnCapabilityProbeTest {

    private static DnDbProfile profile() {
        DnDbProfile p = new DnDbProfile();
        p.setDbHost("db");
        p.setDbPort(1433);
        p.setDbUser("DragonNest");
        return p;
    }

    @Test
    @DisplayName("按 sys.objects 结果判断过程是否存在，并按连接缓存")
    void detectsProceduresAndCaches() {
        DnDbService db = mock(DnDbService.class);
        when(db.query(any(), anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(1);
            if (sql.contains("DNMembership.sys.objects")) {
                return List.of(Map.of("procName", "__NX__CreateAccount"),
                        Map.of("procName", "P_GetCashBalance"));
            }
            return List.of(Map.of("procName", "P_SendDOLISMail"));
        });
        DnCapabilityProbe probe = new DnCapabilityProbe(db);

        Map<String, Boolean> snapshot = probe.refresh(profile());

        assertTrue(snapshot.get(DnDbService.PROC_CREATE_ACCOUNT));
        assertTrue(snapshot.get(DnDbService.PROC_GET_CASH_BALANCE));
        assertTrue(snapshot.get(DnDbService.PROC_SEND_MAIL));
        assertFalse(snapshot.get(DnDbService.PROC_MOD_PASSWORD), "查不到的过程应判定不可用");
        assertTrue(probe.isAvailable(DnDbService.PROC_CREATE_ACCOUNT));
        assertFalse(probe.isAvailable(DnDbService.PROC_MOD_PASSWORD));
        assertFalse(probe.isAvailable("DNMembership.dbo.NotWhitelisted"), "未登记过程一律不可用");

        long queriesAfterRefresh = queryInvocations(db);
        assertEquals(2, queriesAfterRefresh, "DNMembership 与 DNWorld 各查一次");
        assertTrue(probe.isAvailable(profile(), DnDbService.PROC_SEND_MAIL));
        assertEquals(queriesAfterRefresh, queryInvocations(db), "命中缓存后不应再查库");
    }

    @Test
    @DisplayName("探测失败时降级为乐观放行，不隐藏功能")
    void probeFailureDegradesOptimistically() {
        DnDbService db = mock(DnDbService.class);
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenThrow(new IllegalStateException("数据库不可达"));
        DnCapabilityProbe probe = new DnCapabilityProbe(db);

        Map<String, Boolean> snapshot = assertDoesNotThrow(() -> probe.refresh(profile()));

        assertEquals(DnCapabilityProbe.PROBED_PROCEDURES.size(), snapshot.size());
        assertTrue(snapshot.values().stream().allMatch(Boolean::booleanValue));
        assertTrue(probe.isAvailable(DnDbService.PROC_CREATE_ACCOUNT), "探测失败不应隐藏功能");
        assertTrue(probe.isAvailable(profile(), DnDbService.PROC_ADD_RESTRAINT));
        assertTrue(probe.snapshot(profile()).failed(), "快照应标记 probeFailed");
        assertTrue(probe.isAvailable(DnDbService.PROC_SEND_MAIL));
    }

    @Test
    @DisplayName("探测成功但缺少过程 → require 抛 50101")
    void requireThrows50101WhenProcedureMissing() {
        DnDbService db = mock(DnDbService.class);
        when(db.query(any(), anyString(), any(Object[].class))).thenReturn(List.of());
        DnCapabilityProbe probe = new DnCapabilityProbe(db);

        assertFalse(probe.isAvailable(profile(), DnDbService.PROC_CREATE_ACCOUNT));
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> probe.require(profile(), DnDbService.PROC_CREATE_ACCOUNT));
        assertEquals(50101, ex.getCode());
        assertTrue(ex.getMessage().contains("__NX__CreateAccount"), "消息应包含缺失的过程名");
    }

    @Test
    @DisplayName("refresh() 清空缓存后重新探测；capabilities 按固定清单输出")
    void refreshClearsCacheAndCapabilitiesAreListed() {
        DnDbService db = mock(DnDbService.class);
        when(db.query(any(), anyString(), any(Object[].class))).thenReturn(List.of());
        DnCapabilityProbe probe = new DnCapabilityProbe(db);
        probe.refresh(profile());
        long first = queryInvocations(db);

        probe.refresh();
        assertTrue(probe.isAvailable(DnDbService.PROC_CREATE_ACCOUNT), "清空后未探测 → 乐观放行");
        probe.isAvailable(profile(), DnDbService.PROC_CREATE_ACCOUNT);
        assertTrue(queryInvocations(db) > first, "清空缓存后应重新探测");

        List<Map<String, Object>> capabilities = probe.capabilities(profile());
        assertEquals(DnCapabilityProbe.PROBED_PROCEDURES.size(), capabilities.size());
        Map<String, Object> firstCapability = capabilities.get(0);
        assertNotNull(firstCapability.get("name"));
        assertEquals(DnDbService.PROC_CREATE_ACCOUNT, firstCapability.get("proc"));
        assertEquals(false, firstCapability.get("available"));
    }

    @Test
    @DisplayName("缓存按连接档案隔离（不同 host 各自探测）")
    void cacheIsIsolatedPerProfile() {
        DnDbService db = mock(DnDbService.class);
        when(db.query(any(), anyString(), any(Object[].class))).thenAnswer(invocation -> {
            DnDbProfile p = invocation.getArgument(0);
            if ("db-a".equals(p.getDbHost())) {
                return List.of(Map.of("procName", "__NX__CreateAccount"));
            }
            return List.of();
        });
        DnCapabilityProbe probe = new DnCapabilityProbe(db);
        DnDbProfile a = profile();
        a.setDbHost("db-a");
        DnDbProfile b = profile();
        b.setDbHost("db-b");

        assertTrue(probe.isAvailable(a, DnDbService.PROC_CREATE_ACCOUNT));
        assertFalse(probe.isAvailable(b, DnDbService.PROC_CREATE_ACCOUNT));
        assertTrue(probe.isAvailable(a, DnDbService.PROC_CREATE_ACCOUNT));
    }

    private static long queryInvocations(DnDbService db) {
        return Mockito.mockingDetails(db).getInvocations().stream()
                .filter(i -> "query".equals(i.getMethod().getName()))
                .count();
    }
}
