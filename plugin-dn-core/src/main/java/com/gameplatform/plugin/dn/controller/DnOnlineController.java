package com.gameplatform.plugin.dn.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dn.exception.DnBusinessException;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 在线列表 / 踢下线：<b>显式占位，恒返回 code=50101</b>（契约 §9）。
 * <p>
 * 调研 R1：{@code P_GetListConnectedCharacter} / {@code P_GetListCCU} 等过程名存在，
 * 但参数签名未导出；库内也没有可靠的「会话终止」过程。离线臆测参数只会导致实机报错，
 * 因此这里不调用任何存储过程，固定返回「通道待实测确认」。
 *
 * @author GamePlatform
 */
@Slf4j
@RestController
@RequestMapping("/api/plugin/dn")
@RequiredArgsConstructor
public class DnOnlineController {

    /** 在线列表：恒 50101 */
    @GetMapping("/instances/{instanceId}/online")
    public Result<Void> online(@PathVariable Long instanceId) {
        return Result.fail(DnBusinessException.UNSUPPORTED,
                "在线列表通道待实测确认（见调研 R1）");
    }

    /** 踢下线：恒 50101（body {characterName} 仅接收，不使用） */
    @PostMapping("/instances/{instanceId}/kick")
    public Result<Void> kick(@PathVariable Long instanceId,
                             @RequestBody(required = false) KickRequest request) {
        return Result.fail(DnBusinessException.UNSUPPORTED, "踢下线通道待实测确认");
    }

    @Data
    public static class KickRequest {
        private String characterName;
    }
}
