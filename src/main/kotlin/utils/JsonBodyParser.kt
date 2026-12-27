package utils

/**
 * 一个 JSON 叶子参数（字符串 / 数字 / 布尔值）。
 *
 * 偏移量均相对于原始请求体字符串：
 * - 字符串：contentStart/contentEnd 指向引号内部的内容区间，fullStart/fullEnd 包含外层引号
 * - 其他类型：contentStart/contentEnd 与 fullStart/fullEnd 均指向原始 token
 */
data class JsonLeafParameter(
    val path: String,
    val keyName: String,
    val value: String,
    val contentStart: Int,
    val contentEnd: Int,
    val fullStart: Int,
    val fullEnd: Int,
    val isString: Boolean,
    val isNumeric: Boolean = false,
    val isBoolean: Boolean = false
)

data class ParsedJsonBody(
    val leaves: List<JsonLeafParameter>,
    val rootIsObject: Boolean,
    val rootIsArray: Boolean
)

/**
 * 轻量 JSON 解析器，用于遍历 JSON 中的所有叶子参数（包含数组元素），
 * 并记录每个值在原始请求体中的偏移量，方便直接替换而不破坏原有格式。
 *
 * Burp Montoya 的参数解析对 JSON 数组支持不完整，因此这里自行解析。
 */
object JsonBodyParser {

    fun parse(body: String): ParsedJsonBody? {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || (trimmed[0] != '{' && trimmed[0] != '[')) return null
        return try {
            Parser(body).parse()
        } catch (_: JsonParseException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private class JsonParseException : Exception()

    private class Parser(private val text: String) {
        private var pos = 0
        private val leaves = mutableListOf<JsonLeafParameter>()

        fun parse(): ParsedJsonBody {
            skipWhitespace()
            val rootIsObject = peek() == '{'
            val rootIsArray = peek() == '['
            parseValue(path = "", keyName = "")
            skipWhitespace()
            if (pos != text.length) throw JsonParseException()
            return ParsedJsonBody(leaves, rootIsObject, rootIsArray)
        }

        private fun peek(): Char? = if (pos < text.length) text[pos] else null

        private fun skipWhitespace() {
            while (pos < text.length) {
                when (text[pos]) {
                    ' ', '\t', '\n', '\r' -> pos++
                    else -> return
                }
            }
        }

        private fun parseValue(path: String, keyName: String) {
            skipWhitespace()
            when (val c = peek()) {
                '{' -> parseObject(path)
                '[' -> parseArray(path)
                '"' -> parseStringLeaf(path, keyName)
                't', 'f', 'n' -> parseLiteral(path, keyName)
                '-', '+', in '0'..'9' -> parseNumber(path, keyName)
                null -> throw JsonParseException()
                else -> throw JsonParseException()
            }
        }

        private fun parseObject(path: String) {
            pos++ // {
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') throw JsonParseException()
                val key = readStringToken()
                skipWhitespace()
                if (peek() != ':') throw JsonParseException()
                pos++
                val childPath = if (path.isEmpty()) key else "$path.$key"
                parseValue(childPath, key)
                skipWhitespace()
                when (peek()) {
                    ',' -> {
                        pos++
                        continue
                    }

                    '}' -> {
                        pos++
                        return
                    }

                    else -> throw JsonParseException()
                }
            }
        }

        private fun parseArray(path: String) {
            pos++ // [
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return
            }
            var index = 0
            while (true) {
                skipWhitespace()
                val childPath = if (path.isEmpty()) "[$index]" else "$path[$index]"
                parseValue(childPath, keyName = index.toString())
                index++
                skipWhitespace()
                when (peek()) {
                    ',' -> {
                        pos++
                        continue
                    }

                    ']' -> {
                        pos++
                        return
                    }

                    else -> throw JsonParseException()
                }
            }
        }

        private fun parseStringLeaf(path: String, keyName: String) {
            val fullStart = pos
            val decodedPair = readStringTokenWithOffsets()
            leaves.add(
                JsonLeafParameter(
                    path = path,
                    keyName = keyName,
                    value = decodedPair.first,
                    contentStart = fullStart + 1,
                    contentEnd = pos - 1,
                    fullStart = fullStart,
                    fullEnd = pos,
                    isString = true
                )
            )
        }

        private fun readStringToken(): String = readStringTokenWithOffsets().first

        /** 读取一个 JSON 字符串 token，返回解码后的值与结束后的 pos */
        private fun readStringTokenWithOffsets(): Pair<String, Int> {
            if (peek() != '"') throw JsonParseException()
            pos++ // 跳过起始引号
            val contentStart = pos
            while (pos < text.length) {
                val c = text[pos]
                if (c == '\\') {
                    pos += 2
                    continue
                }
                if (c == '"') break
                pos++
            }
            if (pos >= text.length) throw JsonParseException()
            val raw = text.substring(contentStart, pos)
            pos++ // 跳过结束引号
            return decodeJsonString(raw) to pos
        }

        private fun parseLiteral(path: String, keyName: String) {
            val start = pos
            while (pos < text.length && (text[pos].isLetter())) {
                pos++
            }
            if (pos == start) throw JsonParseException()
            val raw = text.substring(start, pos)
            if (raw != "true" && raw != "false" && raw != "null") throw JsonParseException()
            // null 本身没有可注入的值，跳过
            if (raw == "null") return
            leaves.add(
                JsonLeafParameter(
                    path = path,
                    keyName = keyName,
                    value = raw,
                    contentStart = start,
                    contentEnd = pos,
                    fullStart = start,
                    fullEnd = pos,
                    isString = false,
                    isBoolean = true
                )
            )
        }

        private fun parseNumber(path: String, keyName: String) {
            val start = pos
            while (pos < text.length) {
                val c = text[pos]
                if (c.isDigit() || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++
                } else {
                    break
                }
            }
            if (pos == start) throw JsonParseException()
            val raw = text.substring(start, pos)
            leaves.add(
                JsonLeafParameter(
                    path = path,
                    keyName = keyName,
                    value = raw,
                    contentStart = start,
                    contentEnd = pos,
                    fullStart = start,
                    fullEnd = pos,
                    isString = false,
                    isNumeric = true
                )
            )
        }
    }

    private fun decodeJsonString(raw: String): String {
        if (!raw.contains('\\')) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c != '\\' || i + 1 >= raw.length) {
                sb.append(c)
                i++
                continue
            }
            val next = raw[i + 1]
            when (next) {
                '"' -> {
                    sb.append('"')
                    i += 2
                }

                '\\' -> {
                    sb.append('\\')
                    i += 2
                }

                '/' -> {
                    sb.append('/')
                    i += 2
                }

                'b' -> {
                    sb.append('\b')
                    i += 2
                }

                'f' -> {
                    sb.append('\u000C')
                    i += 2
                }

                'n' -> {
                    sb.append('\n')
                    i += 2
                }

                'r' -> {
                    sb.append('\r')
                    i += 2
                }

                't' -> {
                    sb.append('\t')
                    i += 2
                }

                'u' -> {
                    if (i + 5 < raw.length) {
                        val hex = raw.substring(i + 2, i + 6)
                        val code = hex.toIntOrNull(16)
                        if (code != null) {
                            sb.append(code.toChar())
                            i += 6
                            continue
                        }
                    }
                    sb.append(next)
                    i += 2
                }

                else -> {
                    sb.append(next)
                    i += 2
                }
            }
        }
        return sb.toString()
    }
}

/** 解析 JSON 字符串并返回所有叶子参数，解析失败返回 null */
fun parseJsonLeaves(body: String): List<JsonLeafParameter>? = JsonBodyParser.parse(body)?.leaves

/** 将字符串按 JSON 字符串内容规则转义（不包含外层引号） */
fun escapeJsonStringContent(value: String): String {
    val sb = StringBuilder(value.length + 16)
    for (c in value) {
        when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c.code < 0x20) {
                sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            } else {
                sb.append(c)
            }
        }
    }
    return sb.toString()
}

/** 向 JSON 叶子参数追加 payload，返回新的请求体 */
fun appendPayloadToJsonLeaf(body: String, leaf: JsonLeafParameter, payload: String): String {
    return if (leaf.isString) {
        val escaped = escapeJsonStringContent(payload)
        body.substring(0, leaf.contentEnd) + escaped + body.substring(leaf.contentEnd)
    } else {
        // 数字/布尔值沿用原有行为：直接在 token 后追加原始 payload
        body.substring(0, leaf.contentEnd) + payload + body.substring(leaf.contentEnd)
    }
}

/** 将某个 JSON 叶子参数替换为 null，返回新的请求体 */
fun replaceJsonLeafWithNull(body: String, leaf: JsonLeafParameter): String {
    return body.substring(0, leaf.fullStart) + "null" + body.substring(leaf.fullEnd)
}

/** 将指定 JSON 叶子参数全部替换为 null，返回新的请求体 */
fun replaceAllJsonLeavesWithNull(
    body: String,
    leaves: List<JsonLeafParameter>,
    shouldSkip: (JsonLeafParameter) -> Boolean = { false }
): String {
    val targets = leaves.filterNot(shouldSkip).sortedByDescending { it.fullStart }
    if (targets.isEmpty()) return body
    var result = body
    for (leaf in targets) {
        result = result.substring(0, leaf.fullStart) + "null" + result.substring(leaf.fullEnd)
    }
    return result
}
