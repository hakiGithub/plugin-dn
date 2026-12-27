package com.gameplatform.plugin.dn;

import lombok.extern.slf4j.Slf4j;
import org.pf4j.Plugin;
import org.pf4j.PluginWrapper;

/**
 * 龙之谷（Dragon Nest）游戏服务器管理插件主类
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
public class DnPlugin extends Plugin {

    public DnPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    public void start() {
        log.info("DN 插件启动中... pluginId={}, version={}",
                wrapper.getPluginId(), wrapper.getDescriptor().getVersion());
    }

    @Override
    public void stop() {
        log.info("DN 插件已停止");
    }
}
