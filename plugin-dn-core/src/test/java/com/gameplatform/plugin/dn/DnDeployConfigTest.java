package com.gameplatform.plugin.dn;

import com.gameplatform.plugin.dn.deploy.DnDeployConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 龙之谷部署配置节的契约断言。
 */
class DnDeployConfigTest {

    @Test
    @DisplayName("build() 返回含非空 composeTemplate / variables / namedVolumes")
    @SuppressWarnings("unchecked")
    void buildReturnsCompleteSection() {
        Map<String, Object> config = DnDeployConfig.build();

        assertThat(config).containsKey("composeTemplate");
        assertThat((String) config.get("composeTemplate")).isNotBlank();
        assertThat((List<Map<String, Object>>) config.get("variables")).isNotEmpty();
        assertThat((List<String>) config.get("namedVolumes")).isNotEmpty();
    }

    @Test
    @DisplayName("模板不包含 external: true —— 外部卷改为命名卷")
    void templateHasNoExternalVolumes() {
        String template = (String) DnDeployConfig.build().get("composeTemplate");

        assertThat(template).doesNotContain("external: true");
    }

    @Test
    @DisplayName("namedVolumes 与模板里声明的卷一致")
    @SuppressWarnings("unchecked")
    void namedVolumesMatchTemplate() {
        Map<String, Object> config = DnDeployConfig.build();
        String template = (String) config.get("composeTemplate");

        for (String volume : (List<String>) config.get("namedVolumes")) {
            assertThat(template).contains(volume + ":");
        }
    }

    @Test
    @DisplayName("variables 含 SA_PASSWORD 且 required=true")
    @SuppressWarnings("unchecked")
    void saPasswordIsRequired() {
        List<Map<String, Object>> variables = (List<Map<String, Object>>) DnDeployConfig.build().get("variables");

        Optional<Map<String, Object>> saPassword = variables.stream()
                .filter(v -> "SA_PASSWORD".equals(v.get("name")))
                .findFirst();

        assertThat(saPassword).as("必须声明 SA_PASSWORD").isPresent();
        assertThat(saPassword.get().get("required")).isEqualTo(true);
        assertThat(saPassword.get().get("type")).isEqualTo("password");
    }

    @Test
    @DisplayName("模板含 db 与 dndb 两个服务及关键端口")
    void templateDeclaresServicesAndPorts() {
        String template = (String) DnDeployConfig.build().get("composeTemplate");

        assertThat(template).contains("db:");
        assertThat(template).contains("dndb:");
        assertThat(template).contains(DnDeployConfig.DB_IMAGE);
        assertThat(template).contains("${DN_IMAGE}");
        for (String port : List.of("14300", "14400", "14500", "15100", "15104", "18650")) {
            assertThat(template).as("缺少端口映射 %s", port).contains(port + ":");
        }
    }
}
