package com.gameplatform.plugin.dn;

import com.gameplatform.plugin.dn.service.DbConnection;
import com.gameplatform.plugin.dn.service.DnSqlSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 龙之谷 SQL 支撑工具单元测试。
 * <p>
 * 覆盖点都是"写错就会造成线上事故"的地方：
 * <ul>
 *   <li>MD5 必须是大写 32 位（服务端存储过程按此比对，大小写错就登不上）</li>
 *   <li>分页必须是 MSSQL 的 {@code OFFSET..FETCH}（照抄 MySQL 的 LIMIT 会直接语法错）</li>
 *   <li>账号名长度与字符集必须与 {@code varchar(18)} 对齐</li>
 *   <li>连接串必须带 {@code databaseName}，且 {@code toString} 不得泄露密码</li>
 * </ul>
 */
@DisplayName("龙之谷 SQL 支撑工具")
class DnSqlSupportTest {

    @Test
    @DisplayName("md5Upper 返回大写 32 位十六进制")
    void md5UpperIsUpperCaseAnd32Chars() {
        String hash = DnSqlSupport.md5Upper("1234");
        assertEquals("81DC9BDB52D04DC20036DBD8313ED055", hash);
        assertEquals(32, hash.length());
        assertEquals(hash, hash.toUpperCase(), "必须全大写");
    }

    @Test
    @DisplayName("md5Upper 对中文与空串稳定")
    void md5UpperHandlesChineseAndEmpty() {
        assertNull(DnSqlSupport.md5Upper(null));
        assertEquals(32, DnSqlSupport.md5Upper("").length());
        assertEquals(32, DnSqlSupport.md5Upper("龙之谷").length());
    }

    @Test
    @DisplayName("pagingClause 使用 MSSQL 的 OFFSET..FETCH 而非 LIMIT")
    void pagingClauseUsesMssqlSyntax() {
        String first = DnSqlSupport.pagingClause(1, 20);
        assertTrue(first.contains("OFFSET 0 ROWS"), "第 1 页 offset 应为 0，实际: " + first);
        assertTrue(first.contains("FETCH NEXT 20 ROWS ONLY"), "应含 FETCH，实际: " + first);
        assertFalse(first.toUpperCase().contains("LIMIT"), "不得出现 MySQL 的 LIMIT");

        String third = DnSqlSupport.pagingClause(3, 10);
        assertTrue(third.contains("OFFSET 20 ROWS"), "第 3 页每页 10 条 offset 应为 20，实际: " + third);
    }

    @Test
    @DisplayName("pagingClause 对非法入参做安全兜底")
    void pagingClauseClampsInvalidInput() {
        assertTrue(DnSqlSupport.pagingClause(0, 20).contains("OFFSET 0 ROWS"), "页码 0 应兜底为第 1 页");
        assertTrue(DnSqlSupport.pagingClause(-5, 20).contains("OFFSET 0 ROWS"), "负数页码应兜底为第 1 页");
        assertTrue(DnSqlSupport.pagingClause(1, 0).contains("FETCH NEXT 20 ROWS ONLY"), "size 0 应兜底为 20");
        assertTrue(DnSqlSupport.pagingClause(1, 99999).contains("FETCH NEXT 1000 ROWS ONLY"), "超大 size 应封顶 1000");
    }

    @Test
    @DisplayName("validAccountName 与 varchar(18) 约束对齐")
    void validAccountNameMatchesVarchar18() {
        assertFalse(DnSqlSupport.validAccountName("abc"), "3 字符太短（下限 6）");
        assertFalse(DnSqlSupport.validAccountName("a".repeat(19)), "19 字符太长（上限 18）");
        assertFalse(DnSqlSupport.validAccountName("bad name"), "含空格非法");
        assertFalse(DnSqlSupport.validAccountName("bad-name"), "含连字符非法");
        assertFalse(DnSqlSupport.validAccountName(null), "null 非法");

        assertTrue(DnSqlSupport.validAccountName("good_name"), "6~18 且仅字母数字下划线应通过");
        assertTrue(DnSqlSupport.validAccountName("a".repeat(18)), "恰好 18 字符应通过");
        assertTrue(DnSqlSupport.validAccountName("abc123"), "恰好 6 字符应通过");
    }

    @Test
    @DisplayName("DbConnection 连接串含服务名与默认库")
    void jdbcUrlContainsHostAndDatabase() {
        DbConnection conn = DbConnection.from("db", 1433, "DragonNest", "secret", null);
        String url = conn.jdbcUrl();
        assertTrue(url.startsWith("jdbc:sqlserver://db:1433"), "实际: " + url);
        assertTrue(url.contains("databaseName=DNMembership"), "默认库应为 DNMembership，实际: " + url);
        assertTrue(url.contains("encrypt=false"), "私服需关闭加密校验，实际: " + url);
    }

    @Test
    @DisplayName("DbConnection 对缺省值兜底，且 toString 不泄露密码")
    void dbConnectionDefaultsAndMasking() {
        DbConnection conn = DbConnection.from(null, null, null, "topsecret", null);
        assertEquals("db", conn.host());
        assertEquals(1433, conn.port());
        assertEquals("DragonNest", conn.user());
        assertEquals(DbConnection.DEFAULT_DATABASE, conn.database());

        String text = conn.toString();
        assertFalse(text.contains("topsecret"), "toString 绝不能包含密码，实际: " + text);
        assertTrue(text.contains("***"), "密码应被打码，实际: " + text);
    }

    @Test
    @DisplayName("DbConnection.signature 对参数变化敏感")
    void signatureChangesWithParameters() {
        DbConnection a = DbConnection.from("db", 1433, "DragonNest", "p1", null);
        DbConnection b = DbConnection.from("db", 1433, "DragonNest", "p2", null);
        DbConnection c = DbConnection.from("db", 1433, "DragonNest", "p1", null);

        assertEquals(16, a.signature().length(), "签名取 SHA-256 前 16 位");
        assertEquals(a.signature(), c.signature(), "参数相同签名应一致");
        assertFalse(a.signature().equals(b.signature()), "密码不同签名必须不同");
    }
}
