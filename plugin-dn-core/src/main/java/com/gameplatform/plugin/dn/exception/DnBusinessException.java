package com.gameplatform.plugin.dn.exception;

import com.gameplatform.common.exception.BusinessException;

/**
 * 龙之谷插件业务异常。
 * <p>
 * 继承宿主的 {@link BusinessException}：插件子容器里的 {@code @RestControllerAdvice} 不会被主应用的
 * {@code ExceptionHandlerExceptionResolver} 自动发现，而宿主 {@code GlobalExceptionHandler} 会处理
 * {@code BusinessException} 并转成 {@code Result.fail(code, message)}（HTTP 200）。
 * 约定：{@code code=1xxxx} 表示业务错误（含参数校验失败），{@code code=50101} 表示该能力未支持/未实测确认。
 *
 * @author GamePlatform
 */
public class DnBusinessException extends BusinessException {

    /** 能力未支持（契约固定值，勿改） */
    public static final int UNSUPPORTED = 50101;
    /** 参数校验失败 */
    public static final int BAD_REQUEST = 10001;

    public DnBusinessException(int code, String message) {
        super(code, message);
    }

    public DnBusinessException(int code, String message, Throwable cause) {
        super(code, message);
        initCause(cause);
    }

    /** 参数错误快捷构造 */
    public static DnBusinessException badRequest(String message) {
        return new DnBusinessException(BAD_REQUEST, message);
    }

    /** 未支持/待实测确认快捷构造 */
    public static DnBusinessException unsupported(String message) {
        return new DnBusinessException(UNSUPPORTED, message);
    }
}
