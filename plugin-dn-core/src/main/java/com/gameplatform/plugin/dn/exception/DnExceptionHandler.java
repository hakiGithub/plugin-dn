package com.gameplatform.plugin.dn.exception;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.extension.exception.DuplicateExtensionException;
import com.gameplatform.plugin.extension.exception.ExtensionNotFoundException;
import com.gameplatform.plugin.extension.exception.OptimisticLockException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 龙之谷插件统一异常处理：所有异常都转成 {@code Result} 信封（HTTP 200，业务码放 {@code Result.code}）。
 * <p>
 * 前端统一读 {@code res.code}：200 成功、1xxxx 业务错误、50101 能力未支持。
 * 不设置 HTTP 4xx/5xx，避免前端把「账号已存在」这类可预期业务结果当成网络错误。
 *
 * @author GamePlatform
 */
@Slf4j
@RestControllerAdvice
public class DnExceptionHandler {

    @ExceptionHandler(DnBusinessException.class)
    public Result<Void> handleBusiness(DnBusinessException e) {
        log.info("DN 业务错误: code={}, message={}", e.getCode(), e.getMessage());
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Result<Void> handleBadRequest(IllegalArgumentException e) {
        log.info("DN 参数错误: {}", e.getMessage());
        return Result.fail(DnBusinessException.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(ExtensionNotFoundException.class)
    public Result<Void> handleNotFound(ExtensionNotFoundException e) {
        return Result.fail(10004, "资源不存在: " + e.getMessage());
    }

    @ExceptionHandler(DuplicateExtensionException.class)
    public Result<Void> handleDuplicate(DuplicateExtensionException e) {
        return Result.fail(10005, "资源已存在: " + e.getMessage());
    }

    @ExceptionHandler(OptimisticLockException.class)
    public Result<Void> handleOptimisticLock(OptimisticLockException e) {
        return Result.fail(10006, "数据已被他人修改，请刷新后重试");
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> handleUnexpected(Exception e) {
        log.error("DN 插件接口异常", e);
        return Result.fail(15000, "插件内部错误: " + e.getMessage());
    }
}
