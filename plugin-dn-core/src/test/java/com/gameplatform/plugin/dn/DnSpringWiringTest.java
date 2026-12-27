package com.gameplatform.plugin.dn;

import com.gameplatform.plugin.dn.controller.DnAccountController;
import com.gameplatform.plugin.dn.controller.DnCashController;
import com.gameplatform.plugin.dn.controller.DnCharacterController;
import com.gameplatform.plugin.dn.controller.DnLogController;
import com.gameplatform.plugin.dn.controller.DnMailController;
import com.gameplatform.plugin.dn.controller.DnOnlineController;
import com.gameplatform.plugin.dn.controller.DnProfileController;
import com.gameplatform.plugin.dn.controller.DnRestraintController;
import com.gameplatform.plugin.dn.service.DnAccountService;
import com.gameplatform.plugin.dn.service.DnCapabilityProbe;
import com.gameplatform.plugin.dn.service.DnDashboardService;
import com.gameplatform.plugin.dn.service.DnDbProfileService;
import com.gameplatform.plugin.extension.ExtensionClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

/**
 * 插件子容器装配冒烟：模拟宿主子容器（AnnotationConfigApplicationContext.scan(basePackage) + ExtensionClient
 * 单例），确认全部 Service / Controller 都能被构造出来（无缺失依赖、无构造器歧义）。
 */
@DisplayName("DN 插件 Spring 子容器装配")
class DnSpringWiringTest {

    @Test
    @DisplayName("scan(com.gameplatform.plugin.dn) 后 Service 与 8 个 Controller 均可解析")
    void pluginBeansCanBeInstantiated() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.registerBean(ExtensionClient.class, () -> mock(ExtensionClient.class));
        context.scan("com.gameplatform.plugin.dn");
        try {
            context.refresh();

            assertNotNull(context.getBean(DnAccountService.class));
            assertNotNull(context.getBean(DnCapabilityProbe.class));
            assertNotNull(context.getBean(DnDashboardService.class));
            assertNotNull(context.getBean(DnDbProfileService.class));
            assertNotNull(context.getBean(DnAccountController.class));
            assertNotNull(context.getBean(DnCharacterController.class));
            assertNotNull(context.getBean(DnCashController.class));
            assertNotNull(context.getBean(DnMailController.class));
            assertNotNull(context.getBean(DnRestraintController.class));
            assertNotNull(context.getBean(DnLogController.class));
            assertNotNull(context.getBean(DnOnlineController.class));
            assertNotNull(context.getBean(DnProfileController.class));

            assertEquals(8, context.getBeansWithAnnotation(RestController.class).size(),
                    "应有 8 个 @RestController（契约 §1~§9）");
        } finally {
            context.close();
        }
    }
}
