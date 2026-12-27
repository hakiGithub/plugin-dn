package com.gameplatform.plugin.dn.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.extension.DnDbProfileResource;
import com.gameplatform.plugin.extension.ExtensionClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 连接档案单测：密码不回传、留空保留旧值、固定 linkedInstanceId、拒绝未实现的隧道模式。
 */
@DisplayName("DnDbProfileService 连接档案")
class DnDbProfileServiceTest {

    private ExtensionClient extensionClient;
    private DnDbService dbService;
    private DnDbProfileService service;

    @BeforeEach
    void setUp() {
        extensionClient = mock(ExtensionClient.class);
        dbService = mock(DnDbService.class);
        service = new DnDbProfileService(extensionClient, dbService);
        when(extensionClient.get(eq(DnDbProfileResource.class), eq("dn-profile-1"))).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("未配置时 get 返回默认值 + configured=false")
    void getWhenUnconfiguredReturnsDefaults() {
        DnDbProfileService.ProfileVO vo = service.get(1L);
        assertFalse(vo.isConfigured());
        assertEquals("db", vo.getDbHost());
        assertEquals(1433, vo.getDbPort());
        assertEquals("DragonNest", vo.getDbUser());
        assertEquals("direct", vo.getTunnelMode());
        assertFalse(vo.isHasPassword());
        assertEquals(1L, vo.getInstanceId());
    }

    @Test
    @DisplayName("首次保存：创建资源，密码只落库不回传（VO JSON 不含密码明文）")
    void saveCreatesProfileAndNeverReturnsPassword() throws Exception {
        DnDbProfile incoming = new DnDbProfile();
        incoming.setDbHost("127.0.0.1");
        incoming.setDbPort(33579);
        incoming.setDbUser("sa");
        incoming.setDbPassword("SuperSecret!");
        incoming.setLinkedInstanceId(999L);

        DnDbProfileService.ProfileVO vo = service.save(1L, incoming);

        ArgumentCaptor<DnDbProfileResource> captor = ArgumentCaptor.forClass(DnDbProfileResource.class);
        verify(extensionClient).create(captor.capture());
        DnDbProfileResource created = captor.getValue();
        assertEquals("dn-profile-1", created.getName());
        assertEquals("ACTIVE", created.getStatus());
        assertEquals("127.0.0.1", created.getSpec().getDbHost());
        assertEquals(33579, created.getSpec().getDbPort());
        assertEquals("SuperSecret!", created.getSpec().getDbPassword());
        assertEquals(1L, created.getSpec().getLinkedInstanceId(), "linkedInstanceId 强制绑定当前实例");
        assertEquals("mssql", created.getSpec().getDbDriver());

        assertTrue(vo.isHasPassword());
        assertTrue(vo.isConfigured());
        String json = new ObjectMapper().writeValueAsString(vo);
        assertFalse(json.contains("SuperSecret!"), "VO 序列化绝不能包含密码: " + json);
        assertFalse(json.contains("dbPassword"), "VO 不应暴露 dbPassword 字段: " + json);
    }

    @Test
    @DisplayName("更新：dbPassword 留空保留旧值；update 基于读到的资源（带 version）")
    void savePreservesOldPasswordWhenBlank() {
        DnDbProfile oldSpec = new DnDbProfile();
        oldSpec.setDbHost("db");
        oldSpec.setDbPort(1433);
        oldSpec.setDbUser("DragonNest");
        oldSpec.setDbPassword("old-secret");
        oldSpec.setLinkedInstanceId(1L);
        DnDbProfileResource existing = new DnDbProfileResource();
        existing.setId("res-1");
        existing.setName("dn-profile-1");
        existing.setVersion(3);
        existing.setSpec(oldSpec);
        when(extensionClient.get(eq(DnDbProfileResource.class), eq("dn-profile-1")))
                .thenReturn(Optional.of(existing));

        DnDbProfile incoming = new DnDbProfile();
        incoming.setDbHost("10.0.0.8");
        incoming.setDbPort(1433);
        incoming.setDbUser("DragonNest");
        incoming.setDbPassword("   ");
        incoming.setTunnelMode("direct");

        DnDbProfileService.ProfileVO vo = service.save(1L, incoming);

        ArgumentCaptor<DnDbProfileResource> captor = ArgumentCaptor.forClass(DnDbProfileResource.class);
        verify(extensionClient).update(captor.capture());
        DnDbProfileResource updated = captor.getValue();
        assertEquals("res-1", updated.getId());
        assertEquals(3, updated.getVersion(), "必须带原 version 走乐观锁");
        assertEquals("old-secret", updated.getSpec().getDbPassword(), "留空应保留旧密码");
        assertEquals("10.0.0.8", updated.getSpec().getDbHost());
        assertTrue(vo.isHasPassword());
        assertTrue(vo.isConfigured());
        verify(extensionClient, never()).create(any());
    }

    @Test
    @DisplayName("隧道模式暂未实现：显式拒绝（10011），而不是悄悄按直连处理")
    void saveRejectsTunnelMode() {
        DnDbProfile incoming = new DnDbProfile();
        incoming.setDbHost("db");
        incoming.setDbUser("DragonNest");
        incoming.setTunnelMode("tunnel");

        DnBusinessException ex = assertThrows(DnBusinessException.class, () -> service.save(1L, incoming));
        assertEquals(10011, ex.getCode());
        assertTrue(ex.getMessage().contains("隧道"));
        verify(extensionClient, never()).create(any());
        verify(extensionClient, never()).update(any());
    }

    @Test
    @DisplayName("require：未配置档案抛 10010")
    void requireThrowsWhenMissing() {
        DnBusinessException ex = assertThrows(DnBusinessException.class, () -> service.require(1L));
        assertEquals(10010, ex.getCode());
    }

    @Test
    @DisplayName("profile/test：未配置返回 connected=false；已配置调用 DnDbService.testConnection")
    void testReportsConnectivity() {
        assertEquals(false, service.test(1L).get("connected"));

        DnDbProfile spec = new DnDbProfile();
        DnDbProfileResource resource = new DnDbProfileResource();
        resource.setSpec(spec);
        when(extensionClient.get(eq(DnDbProfileResource.class), eq("dn-profile-1")))
                .thenReturn(Optional.of(resource));
        when(dbService.testConnection(spec)).thenReturn(true);

        assertEquals(true, service.test(1L).get("connected"));
        assertEquals("连接成功", service.test(1L).get("message"));
    }
}
