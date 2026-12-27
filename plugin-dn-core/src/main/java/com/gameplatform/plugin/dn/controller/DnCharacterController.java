package com.gameplatform.plugin.dn.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.service.DnCapabilityProbe;
import com.gameplatform.plugin.dn.service.DnCharacterService;
import com.gameplatform.plugin.dn.service.DnDbProfileService;
import com.gameplatform.plugin.dn.service.DnDbService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 角色管理（契约 §4）。
 * <ul>
 *   <li>GET /instances/{id}/characters?accountName= → 走 P_GetListCharacterByAccount；</li>
 *   <li>GET /instances/{id}/characters?keyword= → 按名称搜索 DNWorld.Characters；</li>
 *   <li>GET /instances/{id}/characters/{characterName} → 角色详情。</li>
 * </ul>
 *
 * @author GamePlatform
 */
@Slf4j
@RestController
@RequestMapping("/api/plugin/dn")
@RequiredArgsConstructor
public class DnCharacterController {

    private final DnDbProfileService profileService;
    private final DnCharacterService characterService;
    private final DnCapabilityProbe capabilityProbe;

    @GetMapping("/instances/{instanceId}/characters")
    public Result<Map<String, Object>> list(@PathVariable Long instanceId,
                                            @RequestParam(required = false) String accountName,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String name,
                                            @RequestParam(required = false) String characterName,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        DnDbProfile profile = profileService.require(instanceId);
        if (accountName != null && !accountName.isBlank()) {
            capabilityProbe.require(profile, DnDbService.PROC_LIST_CHARACTER_BY_ACCOUNT);
            return Result.success(characterService.listByAccount(profile, accountName, page, size));
        }
        String searchKeyword = firstNonBlank(keyword, name, characterName);
        return Result.success(characterService.search(profile, searchKeyword, page, size));
    }

    @GetMapping("/instances/{instanceId}/characters/{characterName}")
    public Result<Map<String, Object>> detail(@PathVariable Long instanceId,
                                              @PathVariable String characterName) {
        DnDbProfile profile = profileService.require(instanceId);
        return Result.success(characterService.detail(profile, characterName));
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
