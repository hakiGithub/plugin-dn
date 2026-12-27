package com.gameplatform.plugin.dn.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import com.gameplatform.plugin.dn.service.DnDbProfileService;
import com.gameplatform.plugin.dn.service.DnLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 日志查询（契约 §8）：DNServerLog 按日表 CommonLogs&lt;YYYYMMDD&gt;。
 * <p>表名经白名单 + 日期校验后拼装，keyword 只作为绑定参数，绝不拼接用户输入。
 *
 * @author GamePlatform
 */
@Slf4j
@RestController
@RequestMapping("/api/plugin/dn")
@RequiredArgsConstructor
public class DnLogController {

    private final DnDbProfileService profileService;
    private final DnLogService logService;

    @GetMapping("/instances/{instanceId}/logs")
    public Result<Map<String, Object>> logs(@PathVariable Long instanceId,
                                            @RequestParam(required = false) String date,
                                            @RequestParam(defaultValue = DnLogService.DEFAULT_TYPE) String type,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        DnDbProfile profile = profileService.require(instanceId);
        return Result.success(logService.query(profile, date, type, keyword, page, size));
    }
}
