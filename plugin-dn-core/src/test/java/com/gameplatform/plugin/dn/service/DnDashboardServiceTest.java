package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.extension.DnDbProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 仪表盘聚合单测：字段形状、在线能力恒 false、连接失败/未配置时的降级。
 */
@DisplayName("DnDashboardService 仪表盘")
class DnDashboardServiceTest {

    private static DnDbProfile profile() {
        return new DnDbProfile();
    }

    @Test
    @DisplayName("已连接：返回版本/账号数/角色数/能力清单，onlineSupported 恒 false")
    void dashboardAggregatesWhenConnected() {
        DnDbService db = mock(DnDbService.class);
        DnCapabilityProbe probe = new DnCapabilityProbe(db);
        DnDashboardService service = new DnDashboardService(db, probe);
        DnDbProfile profile = profile();
        when(db.testConnection(profile)).thenReturn(true);
        when(db.query(any(), anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(1);
            if (sql.contains("@@VERSION")) {
                return List.of(Map.of("dbVersion", "Microsoft SQL Server 2019\r\nCopyright"));
            }
            if (sql.contains("COUNT(*) AS total FROM DNMembership.dbo.Accounts")) {
                return List.of(Map.of("total", 10));
            }
            if (sql.contains("COUNT(*) AS total FROM DNWorld.dbo.Characters")) {
                return List.of(Map.of("total", 20));
            }
            if (sql.contains("DNMembership.sys.objects")) {
                return List.of(Map.of("procName", "__NX__CreateAccount"));
            }
            if (sql.contains("DNWorld.sys.objects")) {
                return List.of(Map.of("procName", "P_SendDOLISMail"));
            }
            return List.of();
        });

        Map<String, Object> data = service.dashboard(profile);

        assertEquals(true, data.get("connected"));
        assertEquals("Microsoft SQL Server 2019", data.get("dbVersion"), "只取 @@VERSION 首行");
        assertEquals(10L, data.get("accountCount"));
        assertEquals(20L, data.get("characterCount"));
        assertEquals(false, data.get("onlineSupported"), "在线列表通道未实测，恒 false");
        assertEquals(false, data.get("probeFailed"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> capabilities = (List<Map<String, Object>>) data.get("capabilities");
        assertEquals(DnCapabilityProbe.PROBED_PROCEDURES.size(), capabilities.size());
        Map<String, Object> createAccount = capabilities.stream()
                .filter(c -> DnDbService.PROC_CREATE_ACCOUNT.equals(c.get("proc")))
                .findFirst().orElseThrow();
        assertEquals(true, createAccount.get("available"));
        assertEquals("__NX__CreateAccount", createAccount.get("name"));
        Map<String, Object> modPassword = capabilities.stream()
                .filter(c -> DnDbService.PROC_MOD_PASSWORD.equals(c.get("proc")))
                .findFirst().orElseThrow();
        assertEquals(false, modPassword.get("available"));
    }

    @Test
    @DisplayName("连接失败：不抛异常，connected=false、计数为 null、能力清单为空")
    void dashboardDegradesWhenDisconnected() {
        DnDbService db = mock(DnDbService.class);
        DnCapabilityProbe probe = new DnCapabilityProbe(db);
        DnDashboardService service = new DnDashboardService(db, probe);
        when(db.testConnection(any())).thenReturn(false);

        Map<String, Object> data = service.dashboard(profile());

        assertEquals(false, data.get("connected"));
        assertNull(data.get("accountCount"));
        assertNull(data.get("characterCount"));
        assertEquals(true, data.get("probeFailed"));
        assertTrue(((List<?>) data.get("capabilities")).isEmpty());
        assertEquals(false, data.get("onlineSupported"));
    }

    @Test
    @DisplayName("未配置档案（profile=null）：返回 connected=false + message，不抛异常")
    void dashboardWithoutProfile() {
        DnDbService db = mock(DnDbService.class);
        DnDashboardService service = new DnDashboardService(db, new DnCapabilityProbe(db));

        Map<String, Object> data = service.dashboard(null);

        assertEquals(false, data.get("connected"));
        assertEquals(false, data.get("onlineSupported"));
        assertTrue(String.valueOf(data.get("message")).contains("尚未配置"));
        assertFalse(((List<?>) data.get("capabilities")).iterator().hasNext());
    }
}
