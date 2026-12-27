package com.gameplatform.plugin.dn.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.service.DnDashboardService;
import com.gameplatform.plugin.dn.service.DnDbProfileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 连接档案与仪表盘（契约 §1、§2）。
 * <ul>
 *   <li>GET  /instances/{id}/profile —— 脱敏档案（密码只回 hasPassword）；</li>
 *   <li>PUT  /instances/{id}/profile —— 保存（dbPassword 留空保留旧值）；</li>
 *   <li>POST /instances/{id}/profile/test —— 测试已保存档案连通性；</li>
 *   <li>POST /db/test?instanceId= 或 body 直传档案 —— 契约 §1 脚注允许的直测入口；</li>
 *   <li>GET  /instances/{id}/dashboard —— 仪表盘聚合。</li>
 * </ul>
 *
 * @author GamePlatform
 */
@Slf4j
@RestController
@RequestMapping("/api/plugin/dn")
@RequiredArgsConstructor
public class DnProfileController {

    private final DnDbProfileService profileService;
    private final DnDashboardService dashboardService;

    @GetMapping("/instances/{instanceId}/profile")
    public Result<DnDbProfileService.ProfileVO> getProfile(@PathVariable Long instanceId) {
        return Result.success(profileService.get(instanceId));
    }

    @PutMapping("/instances/{instanceId}/profile")
    public Result<DnDbProfileService.ProfileVO> saveProfile(@PathVariable Long instanceId,
                                                            @RequestBody DnDbProfile profile) {
        return Result.success(profileService.save(instanceId, profile));
    }

    @PostMapping("/instances/{instanceId}/profile/test")
    public Result<Map<String, Object>> testProfile(@PathVariable Long instanceId) {
        return Result.success(profileService.test(instanceId));
    }

    /**
     * 直测入口：优先用 ?instanceId= 已保存档案；否则用 body 里直传的连接档案。
     */
    @PostMapping("/db/test")
    public Result<Map<String, Object>> testDirect(@RequestParam(required = false) Long instanceId,
                                                  @RequestBody(required = false) DnDbProfile profile) {
        if (instanceId != null) {
            return Result.success(profileService.test(instanceId));
        }
        if (profile == null) {
            throw DnBusinessException.badRequest("请提供 instanceId 或直接传连接档案（JSON）");
        }
        return Result.success(profileService.testProfile(profile));
    }

    @GetMapping("/instances/{instanceId}/dashboard")
    public Result<Map<String, Object>> dashboard(@PathVariable Long instanceId) {
        // 未配置档案时返回 connected=false 的仪表盘（不抛 500），前端可提示先去配置
        DnDbProfile profile = profileService.find(instanceId).orElse(null);
        return Result.success(dashboardService.dashboard(profile));
    }
}
