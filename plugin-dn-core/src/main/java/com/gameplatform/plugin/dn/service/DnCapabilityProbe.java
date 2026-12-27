package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 龙之谷存储过程能力探测。
 * <p>
 * 不同私服版本的过程集可能漂移（调研 R2）。本类用只读查询 {@code sys.objects} 判断
 * {@link DnDbService} 白名单里的 {@code PROC_*} 是否真实存在，并按连接档案缓存结果，
 * 供 Controller 在调用前决定功能是否可用。
 *
 * <p><b>降级策略（探测失败时乐观放行）</b>：
 * 探测本身只是一次只读查询；若数据库暂时不可达 / 权限不足导致探测失败，
 * <b>不隐藏功能</b>，而是把所有已知过程视为可用，让真正的业务调用返回准确错误。
 * 只有「探测成功且明确查不到该过程」时才判定为不可用。
 *
 * <p><b>缓存</b>：按连接档案（host:port/user）隔离；首次访问时懒探测。
 * {@link #refresh(DnDbProfile)} 强制重探，{@link #refresh()} 清空全部缓存。
 *
 * @author GamePlatform
 */
@Slf4j
@Component
public class DnCapabilityProbe {

    /** 所有参与探测的存储过程（与 {@link DnDbService} 的 PROC_* 白名单一一对应） */
    public static final List<String> PROBED_PROCEDURES = List.of(
            DnDbService.PROC_CREATE_ACCOUNT,
            DnDbService.PROC_MOD_PASSWORD,
            DnDbService.PROC_GET_CASH_BALANCE,
            DnDbService.PROC_MOD_CASH_BALANCE,
            DnDbService.PROC_LIST_CHARACTER_BY_ACCOUNT,
            DnDbService.PROC_ADD_RESTRAINT,
            DnDbService.PROC_CANCEL_RESTRAINT,
            DnDbService.PROC_LIST_RESTRAINT_FOR_ACCOUNT,
            DnDbService.PROC_LIST_RESTRAINT_FOR_CHARACTER,
            DnDbService.PROC_SEND_MAIL
    );

    /** 允许出现在 sys.objects 查询里的数据库（常量白名单，绝不来自用户输入） */
    private static final Set<String> PROBE_DATABASES = Set.of(
            DnDbService.SCHEMA_MEMBERSHIP, DnDbService.SCHEMA_WORLD);

    private static final String SQL_TEMPLATE =
            "SELECT name AS procName FROM %s.sys.objects"
                    + " WHERE type = ? AND schema_id = SCHEMA_ID(?) AND name IN (%s)";

    private final DnDbService dbService;

    /** 连接签名 → 探测快照 */
    private final Map<String, Snapshot> cache = new ConcurrentHashMap<>();

    /** 最近一次 refresh(profile) 的快照，供无档案参数的 isAvailable(String) 使用 */
    private volatile Snapshot latest;

    public DnCapabilityProbe(DnDbService dbService) {
        this.dbService = dbService;
    }

    /**
     * 探测指定连接上的存储过程存在性并刷新缓存。
     * <p>探测失败不抛异常：返回「全部可用」的降级快照并置 {@code failed=true}。
     *
     * @param profile 连接档案
     * @return 过程全名 → 是否存在（降级时全部为 true）
     */
    public Map<String, Boolean> refresh(DnDbProfile profile) {
        Snapshot snapshot = doProbe(profile);
        cache.put(cacheKey(profile), snapshot);
        latest = snapshot;
        return snapshot.availability();
    }

    /** 清空全部缓存；下一次按档案查询会重新探测 */
    public void refresh() {
        cache.clear();
        latest = null;
    }

    /**
     * 按最近一次 {@link #refresh(DnDbProfile)} 的缓存判断过程是否可用。
     * <p>未探测 / 探测失败 → 乐观返回 true；探测成功但过程不在结果中 → false；未知过程名 → false。
     */
    public boolean isAvailable(String proc) {
        if (!isKnownProcedure(proc)) {
            return false;
        }
        Snapshot snapshot = latest;
        return snapshot == null || snapshot.isAvailable(proc);
    }

    /**
     * 按连接档案判断过程是否可用（首次访问懒探测并缓存）。
     */
    public boolean isAvailable(DnDbProfile profile, String proc) {
        if (!isKnownProcedure(proc)) {
            return false;
        }
        Snapshot snapshot = cache.get(cacheKey(profile));
        if (snapshot == null) {
            snapshot = doProbe(profile);
            cache.put(cacheKey(profile), snapshot);
            latest = snapshot;
        }
        return snapshot.isAvailable(proc);
    }

    /**
     * 调用前守卫：过程不可用时抛 {@code 50101}（能力未支持）。
     */
    public void require(DnDbProfile profile, String proc) {
        if (!isAvailable(profile, proc)) {
            throw new DnBusinessException(DnBusinessException.UNSUPPORTED,
                    "当前数据库缺少存储过程 " + shortName(proc) + "，该功能不可用（请确认服务端版本）");
        }
    }

    /** 取指定档案的探测快照（未探测则先探测） */
    public Snapshot snapshot(DnDbProfile profile) {
        Snapshot snapshot = cache.get(cacheKey(profile));
        if (snapshot == null) {
            snapshot = doProbe(profile);
            cache.put(cacheKey(profile), snapshot);
            latest = snapshot;
        }
        return snapshot;
    }

    /** 供仪表盘展示的能力清单（按 {@link #PROBED_PROCEDURES} 顺序） */
    public List<Map<String, Object>> capabilities(DnDbProfile profile) {
        Snapshot snapshot = snapshot(profile);
        List<Map<String, Object>> list = new ArrayList<>(PROBED_PROCEDURES.size());
        for (String proc : PROBED_PROCEDURES) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", shortName(proc));
            item.put("proc", proc);
            item.put("available", snapshot.isAvailable(proc));
            list.add(item);
        }
        return list;
    }

    /** 过程名是否属于已登记的 PROC_* 白名单 */
    public static boolean isKnownProcedure(String proc) {
        return proc != null && PROBED_PROCEDURES.contains(proc);
    }

    /** 取过程短名（最后一段） */
    public static String shortName(String proc) {
        if (proc == null) {
            return "";
        }
        int idx = proc.lastIndexOf('.');
        return idx >= 0 ? proc.substring(idx + 1) : proc;
    }

    // ==================== 内部实现 ====================

    private Snapshot doProbe(DnDbProfile profile) {
        long now = System.currentTimeMillis();
        try {
            Map<String, List<String>> byDatabase = groupByDatabase();
            Set<String> found = new LinkedHashSet<>();
            for (Map.Entry<String, List<String>> group : byDatabase.entrySet()) {
                String database = group.getKey();
                List<String> names = group.getValue();
                String sql = SQL_TEMPLATE.formatted(database, placeholders(names.size()));
                Object[] params = new Object[names.size() + 2];
                params[0] = "P";
                params[1] = "dbo";
                for (int i = 0; i < names.size(); i++) {
                    params[i + 2] = names.get(i);
                }
                List<Map<String, Object>> rows = dbService.query(profile, sql, params);
                for (Map<String, Object> row : rows) {
                    Object value = row.get("procName");
                    if (value == null) {
                        value = row.get("name");
                    }
                    if (value != null) {
                        found.add(String.valueOf(value));
                    }
                }
            }
            Map<String, Boolean> availability = new LinkedHashMap<>();
            for (String proc : PROBED_PROCEDURES) {
                availability.put(proc, found.contains(shortName(proc)));
            }
            return new Snapshot(true, false, Collections.unmodifiableMap(availability), now);
        } catch (Exception e) {
            // 探测失败 → 乐观降级：不隐藏功能，交给真实调用报错
            log.warn("龙之谷存储过程能力探测失败，降级为全部放行: {}", e.getMessage());
            Map<String, Boolean> availability = new LinkedHashMap<>();
            for (String proc : PROBED_PROCEDURES) {
                availability.put(proc, true);
            }
            return new Snapshot(true, true, Collections.unmodifiableMap(availability), now);
        }
    }

    /** 按库分组（库名全部来自 PROC_* 常量，且在常量白名单内） */
    private static Map<String, List<String>> groupByDatabase() {
        Map<String, List<String>> grouped = new LinkedHashMap<>();
        for (String proc : PROBED_PROCEDURES) {
            int firstDot = proc.indexOf('.');
            int lastDot = proc.lastIndexOf('.');
            if (firstDot <= 0 || lastDot <= firstDot) {
                continue;
            }
            String database = proc.substring(0, firstDot);
            if (!PROBE_DATABASES.contains(database)) {
                continue;
            }
            grouped.computeIfAbsent(database, k -> new ArrayList<>()).add(proc.substring(lastDot + 1));
        }
        return grouped;
    }

    private static String placeholders(int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append(i == 0 ? "?" : ", ?");
        }
        return sb.toString();
    }

    private static String cacheKey(DnDbProfile profile) {
        if (profile == null) {
            return "null";
        }
        return profile.getDbHost() + ":" + profile.getDbPort() + "/" + profile.getDbUser();
    }

    /**
     * 一次能力探测的快照。
     *
     * @param probed       是否已探测
     * @param failed       探测是否失败（失败时 {@link #isAvailable(String)} 乐观返回 true）
     * @param availability 过程全名 → 是否存在
     * @param timestamp    探测时间戳
     */
    public record Snapshot(boolean probed, boolean failed, Map<String, Boolean> availability, long timestamp) {

        /** 过程是否可用：失败/未探测乐观放行；探测成功则严格按结果 */
        public boolean isAvailable(String proc) {
            if (!probed || failed) {
                return true;
            }
            return availability.getOrDefault(proc, false);
        }
    }
}
