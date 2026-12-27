package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.extension.DnDbProfileResource;
import com.gameplatform.plugin.extension.ExtensionClient;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 龙之谷连接档案服务：按实例读写 {@link DnDbProfile}。
 * <p>
 * 存储走 {@link ExtensionClient}（{@link DnDbProfileResource}，每实例一条，name 固定）。
 * 安全约定：
 * <ul>
 *   <li>读取接口只回 {@code hasPassword} 等布尔标志，<b>永不回传</b> dbPassword / sshPassword / sshPrivateKey；</li>
 *   <li>保存时密码留空 = 保留旧值；</li>
 *   <li>当前仅支持 {@code direct} 直连；{@code tunnel} 模式由宿主 SSH 隧道能力后续迭代实现，
 *       这里显式拒绝而不是悄悄按直连处理。</li>
 * </ul>
 *
 * @author GamePlatform
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DnDbProfileService {

    /** 档案资源 name 前缀 */
    public static final String RESOURCE_PREFIX = "dn-profile-";
    /** 直连模式 */
    public static final String MODE_DIRECT = "direct";
    /** SSH 隧道模式（暂未实现） */
    public static final String MODE_TUNNEL = "tunnel";

    private final ExtensionClient extensionClient;
    private final DnDbService dbService;

    /** 实例 → 档案资源 name（固定，天然幂等） */
    public static String resourceName(Long instanceId) {
        if (instanceId == null || instanceId <= 0) {
            throw DnBusinessException.badRequest("instanceId 非法");
        }
        return RESOURCE_PREFIX + instanceId;
    }

    /** 读取完整档案（含明文凭据，仅后端内部使用） */
    public Optional<DnDbProfile> find(Long instanceId) {
        return extensionClient.get(DnDbProfileResource.class, resourceName(instanceId))
                .map(DnDbProfileResource::getSpec);
    }

    /** 读取完整档案，不存在则抛业务异常（提示先配置） */
    public DnDbProfile require(Long instanceId) {
        return find(instanceId).orElseThrow(() -> new DnBusinessException(10010,
                "实例 " + instanceId + " 尚未配置数据库连接档案，请先在「服务器配置」中保存"));
    }

    /** 脱敏档案（未配置时返回默认值 + configured=false，方便前端直接渲染表单） */
    public ProfileVO get(Long instanceId) {
        DnDbProfileResource resource = extensionClient.get(DnDbProfileResource.class, resourceName(instanceId))
                .orElse(null);
        if (resource == null || resource.getSpec() == null) {
            ProfileVO vo = toVO(new DnDbProfile(), null);
            vo.setInstanceId(instanceId);
            vo.setConfigured(false);
            return vo;
        }
        ProfileVO vo = toVO(resource.getSpec(), resource);
        vo.setInstanceId(instanceId);
        vo.setConfigured(true);
        return vo;
    }

    /**
     * 保存档案（不存在则创建，存在则更新）。
     * <p>密码类字段留空（null/空串）保留旧值；首次保存留空则密码为空串。
     */
    public ProfileVO save(Long instanceId, DnDbProfile incoming) {
        if (incoming == null) {
            throw DnBusinessException.badRequest("连接档案不能为空");
        }
        String name = resourceName(instanceId);
        DnDbProfileResource existing = extensionClient.get(DnDbProfileResource.class, name).orElse(null);
        DnDbProfile target = existing != null && existing.getSpec() != null
                ? copyOf(existing.getSpec()) : new DnDbProfile();

        if (incoming.getDbHost() != null && !incoming.getDbHost().isBlank()) {
            target.setDbHost(incoming.getDbHost().trim());
        }
        if (incoming.getDbPort() != null) {
            target.setDbPort(incoming.getDbPort());
        }
        if (incoming.getDbUser() != null && !incoming.getDbUser().isBlank()) {
            target.setDbUser(incoming.getDbUser().trim());
        }
        if (incoming.getDbPassword() != null && !incoming.getDbPassword().isBlank()) {
            target.setDbPassword(incoming.getDbPassword());
        }
        if (incoming.getTunnelMode() != null && !incoming.getTunnelMode().isBlank()) {
            target.setTunnelMode(incoming.getTunnelMode().trim());
        }
        if (incoming.getSshHost() != null) {
            target.setSshHost(incoming.getSshHost());
        }
        if (incoming.getSshPort() != null) {
            target.setSshPort(incoming.getSshPort());
        }
        if (incoming.getSshUser() != null) {
            target.setSshUser(incoming.getSshUser());
        }
        if (incoming.getSshPassword() != null && !incoming.getSshPassword().isBlank()) {
            target.setSshPassword(incoming.getSshPassword());
        }
        if (incoming.getSshPrivateKey() != null && !incoming.getSshPrivateKey().isBlank()) {
            target.setSshPrivateKey(incoming.getSshPrivateKey());
        }

        // 驱动固定 mssql；档案与实例强绑定，不接受前端改写
        target.setDbDriver("mssql");
        target.setLinkedInstanceId(instanceId);
        validate(target);

        if (existing == null) {
            DnDbProfileResource resource = new DnDbProfileResource();
            resource.setName(name);
            resource.setStatus("ACTIVE");
            resource.setSpec(target);
            extensionClient.create(resource);
            log.info("保存龙之谷连接档案: instanceId={}, db={}:{}", instanceId, target.getDbHost(), target.getDbPort());
            return toVO(target, resource);
        }
        existing.setSpec(target);
        extensionClient.update(existing);
        log.info("更新龙之谷连接档案: instanceId={}, db={}:{}", instanceId, target.getDbHost(), target.getDbPort());
        return toVO(target, existing);
    }

    /** 测试已保存档案的连通性（未配置返回 connected=false，不抛异常） */
    public Map<String, Object> test(Long instanceId) {
        Optional<DnDbProfile> profile = find(instanceId);
        if (profile.isEmpty()) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("connected", false);
            result.put("message", "尚未配置数据库连接档案");
            return result;
        }
        return testProfile(profile.get());
    }

    /** 测试任意连接档案（/db/test 直传 profile 时用） */
    public Map<String, Object> testProfile(DnDbProfile profile) {
        boolean ok;
        try {
            ok = dbService.testConnection(profile);
        } catch (Exception e) {
            log.warn("测试龙之谷数据库连接异常: {}", e.getMessage());
            ok = false;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("connected", ok);
        result.put("message", ok ? "连接成功" : "连接失败：请检查数据库地址、端口、账号、密码以及 SQL Server 是否可达");
        return result;
    }

    // ==================== 内部工具 ====================

    private void validate(DnDbProfile spec) {
        if (spec.getDbHost() == null || spec.getDbHost().isBlank()) {
            throw DnBusinessException.badRequest("数据库地址不能为空");
        }
        if (spec.getDbPort() == null || spec.getDbPort() <= 0 || spec.getDbPort() > 65535) {
            throw DnBusinessException.badRequest("数据库端口不合法（1~65535）");
        }
        if (spec.getDbUser() == null || spec.getDbUser().isBlank()) {
            throw DnBusinessException.badRequest("数据库用户不能为空");
        }
        String mode = spec.getTunnelMode() == null || spec.getTunnelMode().isBlank()
                ? MODE_DIRECT : spec.getTunnelMode().trim();
        spec.setTunnelMode(mode);
        if (MODE_TUNNEL.equalsIgnoreCase(mode)) {
            throw new DnBusinessException(10011,
                    "SSH 隧道模式暂未实现，当前仅支持 direct 直连（请填写宿主机可达的 dbHost:dbPort）");
        }
        if (!MODE_DIRECT.equalsIgnoreCase(mode)) {
            throw DnBusinessException.badRequest("不支持的通道模式: " + mode + "（仅支持 direct）");
        }
    }

    private static DnDbProfile copyOf(DnDbProfile s) {
        DnDbProfile c = new DnDbProfile();
        c.setDbHost(s.getDbHost());
        c.setDbPort(s.getDbPort());
        c.setDbUser(s.getDbUser());
        c.setDbPassword(s.getDbPassword());
        c.setDbDriver(s.getDbDriver());
        c.setTunnelMode(s.getTunnelMode());
        c.setSshHost(s.getSshHost());
        c.setSshPort(s.getSshPort());
        c.setSshUser(s.getSshUser());
        c.setSshPassword(s.getSshPassword());
        c.setSshPrivateKey(s.getSshPrivateKey());
        c.setLinkedInstanceId(s.getLinkedInstanceId());
        return c;
    }

    private static ProfileVO toVO(DnDbProfile s, DnDbProfileResource r) {
        ProfileVO vo = new ProfileVO();
        vo.setConfigured(r != null);
        if (r != null) {
            vo.setId(r.getId());
            vo.setName(r.getName());
            vo.setVersion(r.getVersion());
            vo.setInstanceId(s.getLinkedInstanceId());
        }
        vo.setDbHost(s.getDbHost());
        vo.setDbPort(s.getDbPort());
        vo.setDbUser(s.getDbUser());
        vo.setDbDriver(s.getDbDriver());
        vo.setTunnelMode(s.getTunnelMode());
        vo.setSshHost(s.getSshHost());
        vo.setSshPort(s.getSshPort());
        vo.setSshUser(s.getSshUser());
        vo.setLinkedInstanceId(s.getLinkedInstanceId());
        vo.setHasPassword(s.getDbPassword() != null && !s.getDbPassword().isBlank());
        vo.setHasSshPassword(s.getSshPassword() != null && !s.getSshPassword().isBlank());
        vo.setHasSshPrivateKey(s.getSshPrivateKey() != null && !s.getSshPrivateKey().isBlank());
        return vo;
    }

    /**
     * 连接档案 VO：敏感字段一律不回传，只回 {@code hasPassword} 等标志。
     */
    @Data
    public static class ProfileVO {
        private Long instanceId;
        private String id;
        private String name;
        private Integer version;
        private boolean configured;
        private String dbHost;
        private Integer dbPort;
        private String dbUser;
        private String dbDriver;
        private String tunnelMode;
        private String sshHost;
        private Integer sshPort;
        private String sshUser;
        private Long linkedInstanceId;
        private boolean hasPassword;
        private boolean hasSshPassword;
        private boolean hasSshPrivateKey;
    }
}
