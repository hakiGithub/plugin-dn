package com.gameplatform.plugin.dn.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.service.DnAccountService;
import com.gameplatform.plugin.dn.service.DnCapabilityProbe;
import com.gameplatform.plugin.dn.service.DnDbProfileService;
import com.gameplatform.plugin.dn.service.DnDbService;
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
import java.util.Map;

/**
 * 账号管理（契约 §3）。
 *
 * @author GamePlatform
 */
@Slf4j
@RestController
@RequestMapping("/api/plugin/dn")
@RequiredArgsConstructor
public class DnAccountController {

    private final DnDbProfileService profileService;
    private final DnAccountService accountService;
    private final DnCapabilityProbe capabilityProbe;

    @GetMapping("/instances/{instanceId}/accounts")
    public Result<Map<String, Object>> list(@PathVariable Long instanceId,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        DnDbProfile profile = profileService.require(instanceId);
        return Result.success(accountService.list(profile, keyword, page, size));
    }

    /** 注册（__NX__CreateAccount；返回码 0/1/2/3 由 service 映射成 Result.code=10101/10102/10103） */
    @PostMapping("/instances/{instanceId}/accounts")
    public Result<Map<String, Object>> create(@PathVariable Long instanceId,
                                              @RequestBody RegisterRequest request) {
        if (request == null) {
            throw DnBusinessException.badRequest("请求体不能为空");
        }
        DnDbProfile profile = profileService.require(instanceId);
        capabilityProbe.require(profile, DnDbService.PROC_CREATE_ACCOUNT);
        accountService.register(profile, request.getAccountName(), request.getPassword());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("returnCode", 0);
        data.put("accountName", request.getAccountName());
        data.put("message", "注册成功");
        return Result.success(data);
    }

    /** 改密（__NX__ModPassword；明文密码由过程内部算 MD5） */
    @PostMapping("/instances/{instanceId}/accounts/{accountName}/reset-password")
    public Result<Map<String, Object>> resetPassword(@PathVariable Long instanceId,
                                                     @PathVariable String accountName,
                                                     @RequestBody PasswordRequest request) {
        if (request == null) {
            throw DnBusinessException.badRequest("请求体不能为空");
        }
        DnDbProfile profile = profileService.require(instanceId);
        capabilityProbe.require(profile, DnDbService.PROC_MOD_PASSWORD);
        accountService.resetPassword(profile, accountName, request.getPassword());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("accountName", accountName);
        data.put("message", "改密成功");
        return Result.success(data);
    }

    /** 解封：解除该账号下所有生效中的封禁（逐条 P_CancelRestraint） */
    @PostMapping("/instances/{instanceId}/accounts/{accountName}/unlock")
    public Result<Map<String, Object>> unlock(@PathVariable Long instanceId,
                                              @PathVariable String accountName) {
        DnDbProfile profile = profileService.require(instanceId);
        capabilityProbe.require(profile, DnDbService.PROC_CANCEL_RESTRAINT);
        int cancelled = accountService.unlock(profile, accountName);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("accountName", accountName);
        data.put("cancelled", cancelled);
        data.put("message", cancelled > 0 ? "已解除 " + cancelled + " 条封禁" : "该账号当前没有生效中的封禁");
        return Result.success(data);
    }

    @Data
    public static class RegisterRequest {
        private String accountName;
        private String password;
    }

    @Data
    public static class PasswordRequest {
        private String password;
    }
}
