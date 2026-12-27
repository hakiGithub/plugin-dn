package com.gameplatform.plugin.dn.controller;

import com.gameplatform.common.exception.BusinessException;
import com.gameplatform.plugin.dn.exception.DnBusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller 路由契约测试：前缀必须是 /api/plugin/dn/，并逐条核对 10-dn-api-contract.md 的 20 个端点。
 */
@DisplayName("DN Controller 路径契约")
class DnControllerPathTest {

    private static final List<Class<?>> CONTROLLERS = List.of(
            DnProfileController.class,
            DnAccountController.class,
            DnCharacterController.class,
            DnCashController.class,
            DnMailController.class,
            DnRestraintController.class,
            DnLogController.class,
            DnOnlineController.class
    );

    private static final String BASE = "/api/plugin/dn/instances/{instanceId}";

    @Test
    @DisplayName("全部控制器类都带 @RestController，路由以 /api/plugin/dn/ 开头且与契约 20 个端点完全一致")
    void allRoutesMatchContract() {
        Set<String> actual = new TreeSet<>();
        for (Class<?> controller : CONTROLLERS) {
            assertNotNull(controller.getAnnotation(RestController.class),
                    controller.getSimpleName() + " 必须是 @RestController");
            RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
            assertNotNull(classMapping, controller.getSimpleName() + " 缺少类级 @RequestMapping");
            for (Method method : controller.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) {
                    continue;
                }
                assertTrue(mapping.method().length > 0, method.getName() + " 必须声明 HTTP 方法");
                for (String prefix : classMapping.path()) {
                    for (String path : mapping.path()) {
                        String full = (prefix + path).replaceAll("/+", "/");
                        assertTrue(full.startsWith("/api/plugin/dn/"),
                                controller.getSimpleName() + "#" + method.getName() + " 路径前缀错误: " + full);
                        actual.add(mapping.method()[0].name() + " " + full);
                    }
                }
            }
        }

        Set<String> expected = Set.of(
                "GET " + BASE + "/profile",
                "PUT " + BASE + "/profile",
                "POST " + BASE + "/profile/test",
                "POST /api/plugin/dn/db/test",
                "GET " + BASE + "/dashboard",
                "GET " + BASE + "/accounts",
                "POST " + BASE + "/accounts",
                "POST " + BASE + "/accounts/{accountName}/reset-password",
                "POST " + BASE + "/accounts/{accountName}/unlock",
                "GET " + BASE + "/characters",
                "GET " + BASE + "/characters/{characterName}",
                "GET " + BASE + "/cash/{accountName}",
                "POST " + BASE + "/cash/{accountName}",
                "POST " + BASE + "/mail/send",
                "GET " + BASE + "/restraints",
                "POST " + BASE + "/restraints",
                "POST " + BASE + "/restraints/cancel",
                "GET " + BASE + "/logs",
                "GET " + BASE + "/online",
                "POST " + BASE + "/kick"
        );
        assertEquals(expected, actual, "路由集合与 10-dn-api-contract.md 不一致");
    }

    @Test
    @DisplayName("/online 与 /kick 恒返回 Result.code=50101 与契约原文消息")
    void onlineAndKickReturn50101() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new DnOnlineController()).build();

        mockMvc.perform(get("/api/plugin/dn/instances/1/online"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(50101))
                .andExpect(jsonPath("$.message").value("在线列表通道待实测确认（见调研 R1）"));

        mockMvc.perform(post("/api/plugin/dn/instances/1/kick")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"characterName\":\"Hero\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(50101))
                .andExpect(jsonPath("$.message").value("踢下线通道待实测确认"));
    }

    @Test
    @DisplayName("业务异常继承宿主 BusinessException，才能被宿主 GlobalExceptionHandler 转成 Result 信封")
    void businessExceptionIsHandledByHostGlobalHandler() {
        assertTrue(BusinessException.class.isAssignableFrom(DnBusinessException.class),
                "插件子容器的 @RestControllerAdvice 不会被主应用 MVC 发现，必须继承宿主 BusinessException");
    }
}
