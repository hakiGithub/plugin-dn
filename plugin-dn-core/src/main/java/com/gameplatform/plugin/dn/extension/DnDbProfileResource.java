package com.gameplatform.plugin.dn.extension;

import com.gameplatform.api.extension.AbstractExtension;
import com.gameplatform.plugin.extension.ExtensionModel;
import com.gameplatform.plugin.extension.Strategy;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 龙之谷数据库连接档案资源（插件自有数据，{@link Strategy#MODEL_ISOLATED}）。
 * <p>
 * 每个平台实例最多一条档案，name 固定为 {@code dn-profile-{instanceId}}，
 * 业务字段（含敏感凭据）放在 spec（{@link DnDbProfile}）里。
 * 敏感字段明文落库与平台主机凭据先例一致，但 API 永不回传。
 *
 * @author GamePlatform
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ExtensionModel(strategy = Strategy.MODEL_ISOLATED)
public class DnDbProfileResource extends AbstractExtension<DnDbProfile> {
}
