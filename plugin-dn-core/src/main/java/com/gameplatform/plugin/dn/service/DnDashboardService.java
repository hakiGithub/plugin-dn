package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 龙之谷仪表盘聚合服务。
 * <p>
 * 返回契约 §2 的字段：{@code connected / dbVersion / accountCount / characterCount /
 * onlineSupported:false / capabilities:[...]}（另附 {@code probeFailed} 便于前端提示降级）。
 * <p>各项独立容错：单项查询失败只置空并记录错误字段，不让整卡 500。
 * {@code onlineSupported} 恒为 false —— 在线列表通道尚未实测确认（调研 R1）。
 *
 * @author GamePlatform
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DnDashboardService {

    private final DnDbService dbService;
    private final DnCapabilityProbe capabilityProbe;

    public Map<String, Object> dashboard(DnDbProfile profile) {
        Map<String, Object> data = new LinkedHashMap<>();
        boolean connected;
        try {
            connected = dbService.testConnection(profile);
        } catch (Exception e) {
            log.warn("龙之谷仪表盘连接测试异常: {}", e.getMessage());
            connected = false;
        }
        data.put("connected", connected);
        data.put("dbVersion", null);
        data.put("accountCount", null);
        data.put("characterCount", null);
        data.put("onlineSupported", false);
        data.put("probeFailed", false);
        data.put("capabilities", List.of());

        if (profile == null) {
            data.put("probeFailed", true);
            data.put("message", "尚未配置数据库连接档案");
            return data;
        }

        if (connected) {
            // @@VERSION 不需要字符串字面量（DnDbService 禁止 SQL 里的引号）；只取首行展示
            try {
                List<Map<String, Object>> rows = dbService.query(profile, "SELECT @@VERSION AS dbVersion");
                if (!rows.isEmpty()) {
                    data.put("dbVersion", firstLine(rows.get(0).get("dbVersion")));
                }
            } catch (Exception e) {
                data.put("dbVersionError", e.getMessage());
            }
            data.put("accountCount", count(profile,
                    "SELECT COUNT(*) AS total FROM DNMembership.dbo.Accounts", "accountCountError", data));
            data.put("characterCount", count(profile,
                    "SELECT COUNT(*) AS total FROM DNWorld.dbo.Characters WHERE DeleteFlag = 0",
                    "characterCountError", data));

            try {
                DnCapabilityProbe.Snapshot snapshot = capabilityProbe.snapshot(profile);
                data.put("probeFailed", snapshot.failed());
                data.put("capabilities", capabilityProbe.capabilities(profile));
            } catch (Exception e) {
                data.put("probeFailed", true);
                data.put("capabilitiesError", e.getMessage());
            }
        } else {
            data.put("probeFailed", true);
        }
        return data;
    }

    private Long count(DnDbProfile profile, String sql, String errorKey, Map<String, Object> data) {
        try {
            return DnPageResult.countValue(dbService.query(profile, sql));
        } catch (Exception e) {
            data.put(errorKey, e.getMessage());
            return null;
        }
    }

    private static String firstLine(Object version) {
        if (version == null) {
            return null;
        }
        String text = String.valueOf(version).trim();
        int newline = text.indexOf('\n');
        if (newline >= 0) {
            text = text.substring(0, newline).trim();
        }
        return text.length() > 200 ? text.substring(0, 200) : text;
    }
}
