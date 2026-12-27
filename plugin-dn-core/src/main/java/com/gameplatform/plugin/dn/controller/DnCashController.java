package com.gameplatform.plugin.dn.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.service.DnCapabilityProbe;
import com.gameplatform.plugin.dn.service.DnCashService;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 点券管理（契约 §5）。
 * <ul>
 *   <li>GET  /instances/{id}/cash/{accountName} → P_GetCashBalance（OUTPUT 参数）；</li>
 *   <li>POST /instances/{id}/cash/{accountName} body {balance} → P_ModCashBalance（绝对值）。</li>
 * </ul>
 *
 * @author GamePlatform
 */
@Slf4j
@RestController
@RequestMapping("/api/plugin/dn")
@RequiredArgsConstructor
public class DnCashController {

    private final DnDbProfileService profileService;
    private final DnCashService cashService;
    private final DnCapabilityProbe capabilityProbe;

    @GetMapping("/instances/{instanceId}/cash/{accountName}")
    public Result<Map<String, Object>> getBalance(@PathVariable Long instanceId,
                                                  @PathVariable String accountName) {
        DnDbProfile profile = profileService.require(instanceId);
        capabilityProbe.require(profile, DnDbService.PROC_GET_CASH_BALANCE);
        int balance = cashService.getBalance(profile, accountName);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("accountName", accountName);
        data.put("balance", balance);
        return Result.success(data);
    }

    @PostMapping("/instances/{instanceId}/cash/{accountName}")
    public Result<Map<String, Object>> setBalance(@PathVariable Long instanceId,
                                                  @PathVariable String accountName,
                                                  @RequestBody CashRequest request) {
        if (request == null || request.getBalance() == null) {
            throw DnBusinessException.badRequest("balance 不能为空");
        }
        DnDbProfile profile = profileService.require(instanceId);
        capabilityProbe.require(profile, DnDbService.PROC_MOD_CASH_BALANCE);
        int balance = cashService.setBalance(profile, accountName, request.getBalance());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("accountName", accountName);
        data.put("balance", balance);
        data.put("message", "点券已更新为 " + balance);
        return Result.success(data);
    }

    @Data
    public static class CashRequest {
        private Integer balance;
    }
}
