package com.gameplatform.plugin.dn;

import com.gameplatform.plugin.extension.GameEnhancementExtension;
import com.gameplatform.plugin.extension.PluginMenuDeclaration;
import lombok.extern.slf4j.Slf4j;
import org.pf4j.Extension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 龙之谷游戏增强扩展点实现
 * <p>
 * 菜单清单（ADR-0001）须与 frontend/src/router/index.ts 路由严格对齐，
 * 7 项菜单由共享契约 §2.4 固定，不可增删或改名。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Extension
public class DnExtension implements GameEnhancementExtension {

    @Override
    public String getGameCode() {
        return DnConstants.GAME_CODE;
    }

    @Override
    public String getGameName() {
        return DnConstants.GAME_NAME;
    }

    @Override
    public String getVersion() {
        return DnConstants.VERSION;
    }

    @Override
    public String getDescription() {
        return "龙之谷游戏服务器管理插件，提供概览、账号/角色管理、邮件发放、点券管理、封禁管理与日志查询能力（MSSQL 存储过程）";
    }

    @Override
    public List<PluginMenuDeclaration> getMenus() {
        return List.of(
                menu("概览", "/dashboard", "Odometer", 1),
                menu("账号管理", "/accounts", "User", 10),
                menu("角色管理", "/characters", "Avatar", 20),
                menu("邮件发放", "/mail", "Message", 30),
                menu("点券管理", "/cash", "Coin", 40),
                menu("封禁管理", "/restraints", "Lock", 50),
                menu("日志查询", "/logs", "Document", 60)
        );
    }

    @Override
    public Map<String, Object> getManifest() {
        Map<String, Object> manifest = new HashMap<>();
        manifest.put("gameCode", getGameCode());
        manifest.put("gameName", getGameName());
        manifest.put("version", getVersion());
        return manifest;
    }

    private static PluginMenuDeclaration menu(String title, String path, String icon, int order) {
        return PluginMenuDeclaration.builder()
                .title(title)
                .path(path)
                .icon(icon)
                .order(order)
                .requireInstance(true)
                .build();
    }
}
