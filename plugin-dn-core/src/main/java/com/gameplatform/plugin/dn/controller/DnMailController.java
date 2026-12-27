package com.gameplatform.plugin.dn.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.service.DnCapabilityProbe;
import com.gameplatform.plugin.dn.service.DnDbProfileService;
import com.gameplatform.plugin.dn.service.DnDbService;
import com.gameplatform.plugin.dn.service.DnMailService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 邮件发放（契约 §6）。
 * <p>
 * body：{@code {characterIds:"1,2" 或 [1,2], coin, items:[{itemId,count}] 最多 5 组,
 * subject?, content?, senderName?}}；item count=0 的组跳过（传 0 给过程会返回 103407）。
 *
 * @author GamePlatform
 */
@Slf4j
@RestController
@RequestMapping("/api/plugin/dn")
@RequiredArgsConstructor
public class DnMailController {

    private final DnDbProfileService profileService;
    private final DnMailService mailService;
    private final DnCapabilityProbe capabilityProbe;

    @PostMapping("/instances/{instanceId}/mail/send")
    public Result<DnMailService.MailSendResult> send(@PathVariable Long instanceId,
                                                     @RequestBody MailSendRequest request) {
        if (request == null) {
            throw DnBusinessException.badRequest("请求体不能为空");
        }
        DnDbProfile profile = profileService.require(instanceId);
        capabilityProbe.require(profile, DnDbService.PROC_SEND_MAIL);
        List<Long> characterIds = parseCharacterIds(request.getCharacterIds());
        List<DnMailService.MailItem> items = new ArrayList<>();
        if (request.getItems() != null) {
            for (MailItemRequest item : request.getItems()) {
                if (item != null) {
                    items.add(new DnMailService.MailItem(item.getItemId(), item.getCount()));
                }
            }
        }
        long coin = request.getCoin() == null ? 0L : request.getCoin();
        return Result.success(mailService.send(profile, characterIds, coin, items,
                request.getSubject(), request.getContent(), request.getSenderName()));
    }

    /** 兼容 "1,2" 字符串与 [1,2] 数组两种 characterIds 形式 */
    static List<Long> parseCharacterIds(JsonNode node) {
        List<Long> ids = new ArrayList<>();
        if (node == null || node.isNull()) {
            return ids;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                ids.add(parseId(item));
            }
            return ids;
        }
        if (node.isTextual()) {
            String text = node.asText().trim();
            if (text.isEmpty()) {
                return ids;
            }
            for (String part : text.split(",")) {
                String trimmed = part.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                ids.add(parseIdText(trimmed));
            }
            return ids;
        }
        if (node.isIntegralNumber()) {
            ids.add(node.asLong());
            return ids;
        }
        throw DnBusinessException.badRequest("characterIds 格式非法：应为逗号分隔字符串或数字数组");
    }

    private static Long parseId(JsonNode node) {
        if (node == null || node.isNull()) {
            throw DnBusinessException.badRequest("角色 ID 不能为空");
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isTextual()) {
            return parseIdText(node.asText().trim());
        }
        throw DnBusinessException.badRequest("角色 ID 非法: " + node.asText());
    }

    private static Long parseIdText(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw DnBusinessException.badRequest("角色 ID 非法: " + text);
        }
    }

    @Data
    public static class MailSendRequest {
        private JsonNode characterIds;
        private Long coin;
        private List<MailItemRequest> items;
        private String subject;
        private String content;
        private String senderName;
    }

    @Data
    public static class MailItemRequest {
        private Integer itemId;
        private Integer count;
    }
}
