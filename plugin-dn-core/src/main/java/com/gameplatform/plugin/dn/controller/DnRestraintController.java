package com.gameplatform.plugin.dn.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.service.DnCapabilityProbe;
import com.gameplatform.plugin.dn.service.DnDbProfileService;
import com.gameplatform.plugin.dn.service.DnDbService;
import com.gameplatform.plugin.dn.service.DnRestraintService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 封禁管理（契约 §7）。
 * <ul>
 *   <li>GET  /instances/{id}/restraints?targetCode=1&targetName= → P_GetListRestraintForAccount/Character；</li>
 *   <li>POST /instances/{id}/restraints → P_AddRestraint（duration 单位天：缺省 7，0=永久）；</li>
 *   <li>POST /instances/{id}/restraints/cancel → P_CancelRestraint。</li>
 * </ul>
 *
 * @author GamePlatform
 */
@Slf4j
@RestController
@RequestMapping("/api/plugin/dn")
@RequiredArgsConstructor
public class DnRestraintController {

    private final DnDbProfileService profileService;
    private final DnRestraintService restraintService;
    private final DnCapabilityProbe capabilityProbe;

    @GetMapping("/instances/{instanceId}/restraints")
    public Result<List<Map<String, Object>>> list(@PathVariable Long instanceId,
                                                  @RequestParam int targetCode,
                                                  @RequestParam String targetName) {
        DnDbProfile profile = profileService.require(instanceId);
        if (targetCode == DnRestraintService.TARGET_ACCOUNT) {
            capabilityProbe.require(profile, DnDbService.PROC_LIST_RESTRAINT_FOR_ACCOUNT);
        } else if (targetCode == DnRestraintService.TARGET_CHARACTER) {
            capabilityProbe.require(profile, DnDbService.PROC_LIST_RESTRAINT_FOR_CHARACTER);
        }
        return Result.success(restraintService.list(profile, targetCode, targetName));
    }

    @PostMapping("/instances/{instanceId}/restraints")
    public Result<Map<String, Object>> add(@PathVariable Long instanceId,
                                           @RequestBody AddRestraintRequest request) {
        if (request == null) {
            throw DnBusinessException.badRequest("请求体不能为空");
        }
        if (request.getTargetCode() == null || request.getTypeCode() == null) {
            throw DnBusinessException.badRequest("targetCode 与 typeCode 不能为空");
        }
        DnDbProfile profile = profileService.require(instanceId);
        capabilityProbe.require(profile, DnDbService.PROC_ADD_RESTRAINT);
        DnRestraintService.AddResult result = restraintService.add(profile, request.getTargetName(),
                request.getTargetCode(), request.getTypeCode(), request.getReason(), request.getDuration());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("restraintId", result.restraintId());
        data.put("returnCode", result.returnCode());
        data.put("startDate", result.startDate());
        data.put("endDate", result.endDate());
        data.put("message", result.message());
        return Result.success(data);
    }

    @PostMapping("/instances/{instanceId}/restraints/cancel")
    public Result<Map<String, Object>> cancel(@PathVariable Long instanceId,
                                              @RequestBody CancelRestraintRequest request) {
        if (request == null) {
            throw DnBusinessException.badRequest("请求体不能为空");
        }
        if (request.getTargetCode() == null || request.getTypeCode() == null) {
            throw DnBusinessException.badRequest("targetCode 与 typeCode 不能为空");
        }
        DnDbProfile profile = profileService.require(instanceId);
        capabilityProbe.require(profile, DnDbService.PROC_CANCEL_RESTRAINT);
        DnRestraintService.CancelResult result = restraintService.cancel(profile, request.getTargetName(),
                request.getTargetCode(), request.getTypeCode());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("restraintId", result.restraintId());
        data.put("returnCode", result.returnCode());
        data.put("message", result.message());
        return Result.success(data);
    }

    @Data
    public static class AddRestraintRequest {
        private String targetName;
        private Integer targetCode;
        private Integer typeCode;
        private String reason;
        /** 封禁时长（天）：null=默认 7 天，0=永久，负数非法 */
        private Integer duration;
    }

    @Data
    public static class CancelRestraintRequest {
        private String targetName;
        private Integer targetCode;
        private Integer typeCode;
    }
}
