package tests

import utils.JsonBodyParser
import utils.RequestResponseUtils
import utils.appendPayloadToJsonLeaf
import utils.escapeJsonStringContent
import utils.parseJsonLeaves
import utils.replaceAllJsonLeavesWithNull
import utils.replaceJsonLeafWithNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonBodyParserTest {

    @Test
    fun `parses nested objects and arrays from issue 12 example`() {
        val body = """{"a":{"b":"2"},"c":10,"d":["e","f"],"g":"h"}"""
        val parsed = JsonBodyParser.parse(body)
        assertNotNull(parsed)
        assertTrue(parsed.rootIsObject)

        val leaves = parsed.leaves
        assertEquals(listOf("a.b", "c", "d[0]", "d[1]", "g"), leaves.map { it.path })
        assertEquals("2", leaves[0].value)
        assertEquals("10", leaves[1].value)
        assertTrue(leaves[1].isNumeric)
        assertEquals("e", leaves[2].value)
        assertEquals("f", leaves[3].value)
        assertEquals("h", leaves[4].value)
        assertTrue(leaves[2].isString)
        assertTrue(leaves[3].isString)
    }

    @Test
    fun `appends payload to array element only`() {
        val body = """{"d":["e","f"],"g":"h"}"""
        val leaves = JsonBodyParser.parse(body)!!.leaves
        val leafF = leaves.first { it.path == "d[1]" }
        val updated = appendPayloadToJsonLeaf(body, leafF, "'")
        assertEquals("""{"d":["e","f'"],"g":"h"}""", updated)
        // 可再次解析，确认结构仍然合法
        assertEquals("f'", JsonBodyParser.parse(updated)!!.leaves.first { it.path == "d[1]" }.value)
    }

    @Test
    fun `escapes quotes and backslashes inside json string`() {
        val body = """{"name":"abc"}"""
        val leaf = JsonBodyParser.parse(body)!!.leaves.single()
        val updated = appendPayloadToJsonLeaf(body, leaf, "\"'\\")
        assertEquals("""{"name":"abc\"'\\"}""", updated)
        val reparsed = JsonBodyParser.parse(updated)
        assertNotNull(reparsed)
        assertEquals("abc\"'\\", reparsed.leaves.single().value)
        assertEquals("a\\\"b\\\\c", escapeJsonStringContent("a\"b\\c"))
    }

    @Test
    fun `replaces single leaf with null`() {
        val body = """{"a":{"b":"2"},"d":["e","f"]}"""
        val leaves = JsonBodyParser.parse(body)!!.leaves
        val leaf = leaves.first { it.path == "d[1]" }
        assertEquals("""{"a":{"b":"2"},"d":["e",null]}""", replaceJsonLeafWithNull(body, leaf))
    }

    @Test
    fun `replaces all leaves with null`() {
        val body = """{"a":{"b":"2"},"c":10,"d":["e","f"],"g":"h"}"""
        val leaves = JsonBodyParser.parse(body)!!.leaves
        val updated = replaceAllJsonLeavesWithNull(body, leaves)
        assertEquals("""{"a":{"b":null},"c":null,"d":[null,null],"g":null}""", updated)
    }

    @Test
    fun `replaces all leaves with null skipping special names`() {
        val body = """{"page":1,"name":"x"}"""
        val leaves = JsonBodyParser.parse(body)!!.leaves
        val updated = replaceAllJsonLeavesWithNull(body, leaves) { it.keyName.contains("page") }
        assertEquals("""{"page":1,"name":null}""", updated)
    }

    @Test
    fun `parses escaped string values`() {
        val body = """{"a":"line\nquote\"end"}"""
        val parsed = JsonBodyParser.parse(body)
        assertNotNull(parsed)
        assertEquals("line\nquote\"end", parsed.leaves.single().value)
        val updated = appendPayloadToJsonLeaf(body, parsed.leaves.single(), "'")
        assertTrue(updated.contains("\\n"))
        assertEquals("line\nquote\"end'", JsonBodyParser.parse(updated)!!.leaves.single().value)
    }

    @Test
    fun `returns null on invalid json`() {
        assertNull(JsonBodyParser.parse("not json"))
        assertNull(JsonBodyParser.parse("{\"a\": }"))
        assertNull(JsonBodyParser.parse("{\"a\":\"unterminated}"))
    }

    @Test
    fun `parses root array`() {
        val parsed = JsonBodyParser.parse("""[{"id":1},{"id":2}]""")
        assertNotNull(parsed)
        assertTrue(parsed.rootIsArray)
        assertEquals(listOf("[0].id", "[1].id"), parsed.leaves.map { it.path })
    }

    @Test
    fun `parseJsonLeaves helper returns leaves`() {
        val leaves = parseJsonLeaves("""{"x":["a","b"]}""")
        assertEquals(2, leaves?.size)
    }
}

class DetectionHelperTest {

    @Test
    fun `detects sql error signatures`() {
        val utils = RequestResponseUtils()
        assertTrue(!utils.checkErrorSQLException("You have an error in your SQL syntax; check the manual").isNullOrEmpty())
        assertTrue(!utils.checkErrorSQLException("ORA-12345: table or view does not exist").isNullOrEmpty())
        assertTrue(!utils.checkErrorSQLException("java.sql.SQLSyntaxErrorException: ...").isNullOrEmpty())
        assertTrue(!utils.checkErrorSQLException("PostgreSQL query failed: ERROR").isNullOrEmpty())
        assertTrue(utils.checkErrorSQLException("hello world normal page").isNullOrEmpty())
        // 低置信度关键词不再作为 SQL 报错特征（降低误报）
        assertTrue(utils.checkErrorSQLException("This page explains INSERT INTO statements").isNullOrEmpty())
    }

    @Test
    fun `parses time based delay payloads`() {
        val utils = RequestResponseUtils()
        assertEquals(5000L, utils.parseTimeDelayMs("' AND SLEEP(5)-- "))
        assertEquals(3000L, utils.parseTimeDelayMs("' OR pg_sleep(3)--"))
        assertEquals(5000L, utils.parseTimeDelayMs("'; WAITFOR DELAY '0:0:5'--"))
        assertNull(utils.parseTimeDelayMs("' OR '1'='1"))
    }

    @Test
    fun `detects time based injection with baseline`() {
        val utils = RequestResponseUtils()
        assertTrue(utils.isTimeBasedInjection("' AND SLEEP(5)-- ", 5600, 200))
        assertFalse(utils.isTimeBasedInjection("' AND SLEEP(5)-- ", 400, 200))
        // 服务端本身很慢时，不应误判
        assertFalse(utils.isTimeBasedInjection("' AND SLEEP(5)-- ", 2500, 4000))
        assertFalse(utils.isTimeBasedInjection("' OR '1'='1", 10000, 200))
    }
}
