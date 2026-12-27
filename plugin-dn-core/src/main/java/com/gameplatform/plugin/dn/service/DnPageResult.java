package com.gameplatform.plugin.dn.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分页响应封装：统一为 {@code {records,total,current,size}}（契约 §3）。
 *
 * @author GamePlatform
 */
public final class DnPageResult {

    private DnPageResult() {
    }

    /** 页码兜底：最小 1（与 {@link DnSqlSupport#pagingClause(int, int)} 一致） */
    public static int safePage(int page) {
        return Math.max(page, 1);
    }

    /** 每页条数兜底：非法值 20，上限 1000（与 pagingClause 一致） */
    public static int safeSize(int size) {
        return size <= 0 ? 20 : Math.min(size, 1000);
    }

    public static Map<String, Object> of(List<?> records, long total, int page, int size) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", total);
        result.put("current", safePage(page));
        result.put("size", safeSize(size));
        return result;
    }

    /** 把 COUNT(*) 的返回值转成 long（空结果 / null 视为 0） */
    public static long countValue(List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) {
            return 0L;
        }
        Object value = rows.get(0).get("total");
        if (value == null) {
            value = rows.get(0).values().iterator().next();
        }
        return value instanceof Number n ? n.longValue() : 0L;
    }
}
