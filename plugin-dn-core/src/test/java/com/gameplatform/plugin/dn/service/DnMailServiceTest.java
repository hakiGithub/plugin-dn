package com.gameplatform.plugin.dn.service;

import com.gameplatform.plugin.dn.exception.DnBusinessException;
import com.gameplatform.plugin.dn.extension.DnDbProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 邮件发送单测：5 组上限、0 数量组跳过、P_SendDOLISMail 74 个位置参数装配、目标角色校验、返回码映射。
 */
@DisplayName("DnMailService 邮件发送")
class DnMailServiceTest {

    private DnDbService db;
    private DnMailService service;
    private DnDbProfile profile;

    @BeforeEach
    void setUp() {
        db = mock(DnDbService.class);
        service = new DnMailService(db);
        profile = new DnDbProfile();
    }

    private static List<DnMailService.MailItem> items(int count) {
        List<DnMailService.MailItem> list = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            list.add(new DnMailService.MailItem(1000 + i, i));
        }
        return list;
    }

    // ==================== 5 组上限 / 0 数量跳过 ====================

    @Test
    @DisplayName("有效物品超过 5 组 → 10001，且不触碰数据库")
    void rejectsMoreThanFiveItemGroups() {
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.send(profile, List.of(1L), 0, items(6), null, null, null));
        assertEquals(10001, ex.getCode());
        assertTrue(ex.getMessage().contains("5"), "消息应提示 5 组上限，实际: " + ex.getMessage());
        verifyNoInteractions(db);
    }

    @Test
    @DisplayName("count=0 / null 的组先跳过，再按有效组数判 5 组上限")
    void skipsZeroCountGroupsBeforeLimitCheck() {
        List<DnMailService.MailItem> sixWithOneZero = new ArrayList<>(items(5));
        sixWithOneZero.add(new DnMailService.MailItem(9999, 0));
        List<DnMailService.MailItem> normalized = DnMailService.normalizeItems(sixWithOneZero);
        assertEquals(5, normalized.size(), "0 数量组应被跳过，剩余 5 组合法");
        assertTrue(normalized.stream().noneMatch(i -> i.count() == 0));

        List<DnMailService.MailItem> withNullCount = new ArrayList<>(items(5));
        withNullCount.add(new DnMailService.MailItem(9999, null));
        assertEquals(5, DnMailService.normalizeItems(withNullCount).size(), "null 数量同样跳过");

        assertEquals(0, DnMailService.normalizeItems(null).size());
        assertEquals(0, DnMailService.normalizeItems(List.of(new DnMailService.MailItem(1, 0))).size());
    }

    @Test
    @DisplayName("非法物品数量/ID 被拒绝")
    void rejectsInvalidItems() {
        assertThrows(DnBusinessException.class,
                () -> DnMailService.normalizeItems(List.of(new DnMailService.MailItem(1, -1))));
        assertThrows(DnBusinessException.class,
                () -> DnMailService.normalizeItems(List.of(new DnMailService.MailItem(null, 1))));
        assertThrows(DnBusinessException.class,
                () -> DnMailService.normalizeItems(List.of(new DnMailService.MailItem(0, 1))));
        assertThrows(DnBusinessException.class,
                () -> DnMailService.normalizeItems(List.of(new DnMailService.MailItem(1, 40000))));
    }

    // ==================== 参数装配 ====================

    @Test
    @DisplayName("74 个位置参数：金币/物品/属性默认值正确，未使用的组与尾部参数为 NULL（不能是 0）")
    void buildMailParamsPlacesAllPositions() {
        Object[] p = DnMailService.buildMailParams(List.of(45L, 46L), 1000L,
                List.of(new DnMailService.MailItem(805309184, 1)), "补偿", "请查收", "GM");

        assertEquals(74, p.length, "必须覆盖 P_SendDOLISMail 的全部 74 个参数");
        assertEquals(0, p[0], "@intAuditLogID");
        assertEquals("GM", p[1], "@nvcSenderName");
        assertEquals(2, p[2], "@inyReceiverTarget=2 直接指定角色");
        assertNull(p[3], "@vchCertKey");
        assertEquals("45,46", p[4], "@vchCharacterIDs");
        assertNull(p[5], "@nvcCharacterNames");
        assertEquals("补偿", p[6], "@nvcSubject");
        assertEquals("请查收", p[7], "@nvcContent");
        assertEquals(1000L, p[8], "@inbAttachCoin");

        // 第 1 组
        assertEquals(805309184, p[9], "@intItemID1");
        assertEquals(1, p[10], "@insItemCount1");
        assertEquals(0, p[11], "@insItemDurability1");
        assertEquals(0, p[12], "@intRandomSeed1");
        assertEquals(0, p[13], "@inyItemLevel1");
        assertEquals(0, p[14], "@inyItemPotential1");
        assertEquals(Boolean.TRUE, p[15], "@bitSoulBoundFlag1");
        assertEquals(0, p[16], "@inySealCount1");
        assertEquals(0, p[17], "@inyItemOption1");
        assertEquals(Boolean.TRUE, p[18], "@bitEternityFlag1");
        assertEquals(0, p[19], "@intItemLifespan1");
        assertEquals(0, p[20], "@inyDragonJewelType1");

        // 第 2~5 组全部 NULL：尤其 count 不能传 0，否则过程返回 103407
        for (int i = 21; i <= 68; i++) {
            assertNull(p[i], "未使用物品组位置 " + i + " 必须为 null");
        }
        assertNull(p[69], "@dtsSendDate");
        assertNull(p[70], "@dtsMailScheduleExpireDate");
        assertNull(p[71], "@bitGambleReward");
        assertEquals(43200, p[72], "@intMailLifespan 默认 30 天");
        assertNull(p[73], "@inyMailTabCode");
    }

    @Test
    @DisplayName("第 2 组物品落在偏移 21 的位置")
    void buildMailParamsPlacesSecondGroup() {
        Object[] p = DnMailService.buildMailParams(List.of(1L), 0L,
                List.of(new DnMailService.MailItem(11, 2), new DnMailService.MailItem(22, 3)),
                "s", "c", "GM");
        assertEquals(11, p[9]);
        assertEquals(2, p[10]);
        assertEquals(22, p[21]);
        assertEquals(3, p[22]);
        assertEquals(Boolean.TRUE, p[27]);
        assertEquals(Boolean.TRUE, p[30]);
    }

    // ==================== send 流程 ====================

    @Test
    @DisplayName("发送前校验目标角色存在；角色 ID 去重后逗号拼接传给过程")
    void sendValidatesTargetsAndCallsProcedure() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("characterId", 1L), Map.of("characterId", 2L)));
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_SEND_MAIL), any(Object[].class)))
                .thenReturn(0);

        DnMailService.MailSendResult result = service.send(profile, List.of(1L, 2L, 1L), 100L,
                List.of(new DnMailService.MailItem(805309184, 1), new DnMailService.MailItem(2, 0)),
                "补偿", "请查收", "GM");

        assertEquals(0, result.returnCode());
        assertEquals(List.of(1L, 2L), result.characterIds(), "重复 ID 应去重");
        assertEquals(1, result.itemGroupCount(), "count=0 的组不计入");
        assertEquals(100L, result.coin());

        List<Invocation> queries = Mockito.mockingDetails(db).getInvocations().stream()
                .filter(i -> "query".equals(i.getMethod().getName())).toList();
        assertEquals(1, queries.size(), "发送前应查询一次目标角色");
        String targetSql = queries.get(0).getArgument(1);
        assertTrue(targetSql.contains("FROM DNWorld.dbo.Characters"), "实际: " + targetSql);
        assertTrue(targetSql.contains("CharacterID IN (?, ?)"), "实际: " + targetSql);
        assertTrue(targetSql.contains("DeleteFlag = 0"), "已删除角色不算存在");
        Object[] targetArgs = varargs(queries.get(0));
        assertEquals(2, targetArgs.length);
        assertEquals(1L, targetArgs[0]);
        assertEquals(2L, targetArgs[1]);

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedureForReturnCode(eq(profile), eq(DnDbService.PROC_SEND_MAIL), captor.capture());
        Object[] params = captor.getValue();
        assertEquals(74, params.length);
        assertEquals("1,2", params[4]);
        assertEquals(805309184, params[9]);
        assertEquals(1, params[10]);
        assertNull(params[21], "第 2 组未使用 → null");
        assertEquals(100L, params[8]);
    }

    @Test
    @DisplayName("目标角色不存在/已删除 → 10401，且不调用发信过程")
    void sendRejectsMissingTargetBeforeCallingProcedure() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("characterId", 1L)));

        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.send(profile, List.of(1L, 2L), 10L, List.of(), null, null, null));
        assertEquals(10401, ex.getCode());
        assertTrue(ex.getMessage().contains("2"), "消息应包含缺失的角色 ID");
        verify(db, never()).callProcedureForReturnCode(any(), anyString(), any(Object[].class));
    }

    @Test
    @DisplayName("金币与物品同时为空 → 10001，不触碰数据库")
    void sendRejectsEmptyCoinAndItems() {
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.send(profile, List.of(1L), 0L, List.of(), null, null, null));
        assertEquals(10001, ex.getCode());
        verifyNoInteractions(db);
    }

    @Test
    @DisplayName("金币为负 / 角色 ID 非法 / 超过 500 个角色 → 10001")
    void sendRejectsInvalidArguments() {
        assertThrows(DnBusinessException.class,
                () -> service.send(profile, List.of(1L), -1L, List.of(), null, null, null));
        assertThrows(DnBusinessException.class,
                () -> service.send(profile, List.of(0L), 1L, List.of(), null, null, null));
        assertThrows(DnBusinessException.class,
                () -> service.send(profile, List.of(), 1L, List.of(), null, null, null));

        List<Long> tooMany = new ArrayList<>();
        for (long i = 1; i <= 501; i++) {
            tooMany.add(i);
        }
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.send(profile, tooMany, 1L, List.of(), null, null, null));
        assertEquals(10001, ex.getCode());
        verifyNoInteractions(db);
    }

    @Test
    @DisplayName("过程返回码映射：103102/103193/103214/103407/100 → 对应业务码")
    void mapsProcedureReturnCodes() {
        assertEquals(10402, DnMailService.sendFailure(103102).getCode());
        assertEquals(10403, DnMailService.sendFailure(103193).getCode());
        assertEquals(10404, DnMailService.sendFailure(103214).getCode());
        assertEquals(10405, DnMailService.sendFailure(103407).getCode());
        assertEquals(10406, DnMailService.sendFailure(100).getCode());
        assertEquals(10408, DnMailService.sendFailure(999999).getCode());

        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("characterId", 1L)));
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_SEND_MAIL), any(Object[].class)))
                .thenReturn(103407);
        DnBusinessException ex = assertThrows(DnBusinessException.class,
                () -> service.send(profile, List.of(1L), 0L,
                        List.of(new DnMailService.MailItem(1, 1)), null, null, null));
        assertEquals(10405, ex.getCode());
    }

    @Test
    @DisplayName("标题/正文/发件人缺省值与截断")
    void appliesDefaultsAndTruncatesTextFields() {
        when(db.query(any(), anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("characterId", 1L)));
        when(db.callProcedureForReturnCode(any(), eq(DnDbService.PROC_SEND_MAIL), any(Object[].class)))
                .thenReturn(0);
        String longSubject = "x".repeat(80);
        String longContent = "y".repeat(400);

        assertDoesNotThrow(() -> service.send(profile, List.of(1L), 1L, List.of(),
                longSubject, longContent, "  "));

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(db).callProcedureForReturnCode(eq(profile), eq(DnDbService.PROC_SEND_MAIL), captor.capture());
        Object[] params = captor.getValue();
        assertEquals(50, ((String) params[6]).length(), "subject 截断到 nvarchar(50)");
        assertEquals(300, ((String) params[7]).length(), "content 截断到 nvarchar(300)");
        assertEquals("GM", params[1], "空白 senderName 用默认值");
    }

    private static Object[] varargs(Invocation invocation) {
        Object[] args = invocation.getArguments();
        if (args.length == 3 && args[2] instanceof Object[] array) {
            return array;
        }
        Object[] rest = new Object[Math.max(0, args.length - 2)];
        System.arraycopy(args, 2, rest, 0, rest.length);
        return rest;
    }
}
