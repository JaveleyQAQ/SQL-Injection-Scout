package utils

import burp.api.montoya.core.Marker
import burp.api.montoya.core.ToolType
import burp.api.montoya.http.handler.HttpResponseReceived
import burp.api.montoya.http.message.ContentType
import burp.api.montoya.http.message.HttpRequestResponse
import burp.api.montoya.http.message.params.HttpParameterType
import burp.api.montoya.http.message.params.ParsedHttpParameter
import burp.api.montoya.http.message.requests.HttpRequest
import burp.api.montoya.http.message.responses.HttpResponse
import burp.api.montoya.logging.Logging
import com.nickcoblentz.montoya.withUpdatedContentLength
import config.Configs
import model.logentry.LogEntry
import model.logentry.ModifiedLogDataModel
import java.math.BigInteger
import java.security.MessageDigest
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException
import kotlin.collections.map

class RequestResponseUtils {
    private val configs = Configs.INSTANCE

    fun getResponseTile(body: ByteArray?): String {
        if (body?.isEmpty() == true) {
            return " "
        }
        val pattern = Pattern.compile(
            "<\\s*title.*?>([^<]+)<\\s*/\\s*title>",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL
        );
        val bodyString = java.lang.String(body, Charsets.UTF_8)
        val matcher = pattern.matcher(bodyString)
        if (matcher.find()) {
            return matcher.group(1).trim()
        }
        return ""
    }

    fun checkErrorSQLException(text: String): String? {
        if (text.isNullOrEmpty()) return null
//        println("开始检查 checkErrorSQLException ")
        val cleanedText = text.replace("\\n|\\r|\\r\\n".toRegex(), "")
        for (rule in configs.ERROR_SYNTAX) {
            try {
                val pattern = Pattern.compile(rule, Pattern.CASE_INSENSITIVE)
                if (pattern.matcher(cleanedText).find()) {
                    return rule
                }
            } catch (_: PatternSyntaxException) {
                // 忽略用户/内置规则中可能出现的非法正则，避免影响其他规则匹配
            }
        }
        return ""
    }

    fun checkBoringWordInResponse(responses: HttpResponse): String? {
        /**
         * 对response进行boringWords检测
         */
        val response = java.lang.String(responses.body().bytes, Charsets.UTF_8)
        if (response.isNullOrEmpty()) return null
        val cleanedText = response.replace("\\n|\\r|\\r\\n".toRegex(), "")

        for (rule in configs.boringWords) {
            val pattern = Pattern.compile(rule)
            if (pattern.matcher(cleanedText).find()) {
                return rule
            }
        }
        return null
    }

    fun isBoringWordInResponse(responses: HttpResponse):Boolean{
        return  checkBoringWordInResponse(responses).isNullOrEmpty()?:false
    }

    /**
     * 处理流量是否为可值得扫描的
     *  @param 1. 不为OPTIONS
     *  @param 2. responseTYpe值得扫描
     *  @param 3. 参数个数不超出范围
     */
    fun isRequestAllowed(logs: LogEntry, output: Logging, tmpParametersMD5: String, httpRequestResponse: HttpRequestResponse): Boolean {

        val originalRequest = httpRequestResponse.request()
        //1. Skip OPTIONS
        if (originalRequest.method().equals("OPTIONS", ignoreCase = true)) {
            return false
        }
        // 2. 检查 URL 正则匹配和文件扩展名
        if (isAllowedRequestFileExtension(originalRequest) && skipRegexURL(originalRequest.path())) {
            logs.markRequestWithSkipRegexURL(tmpParametersMD5, httpRequestResponse)
            output.logToError("${originalRequest.path()} 正则匹配跳过扫描！")
            return false
        }
        if (getAllowedParamsCounts(originalRequest) > configs.maxAllowedParameterCount) {
            logs.markRequestWithExcessiveParameters(tmpParametersMD5, httpRequestResponse)
            output.logToError("${httpRequestResponse.request().path()} 请求参数超出允许最大参数数量！")
            return false
        }

        // 3. 检查 响应 状态码 配置选项
        val response = httpRequestResponse.response()
        if (isAllowedResponseType(response)
            //           && isAllowedParamsCounts(originalRequest)
            && isAllowedResponseStatus(response)

        ) {
            // 判断请求中不仅仅是包含Cookie（JSON 数组参数同样需要计入）
            return getNonCookieParameterCount(originalRequest) > 0
        }
        return false
    }

    fun skipRegexURL(url: String): Boolean {
        return Regex(configs.neverScanRegex, RegexOption.IGNORE_CASE).containsMatchIn(url)
    }

    private fun isAllowedResponseType(response: HttpResponse): Boolean {
        return !configs.allowedMimeTypeMimeType.none { it == response.mimeType().toString() }
    }

    fun isAllowedRequestFileExtension(request: HttpRequest): Boolean {
        return configs.uninterestingType.none { request.fileExtension().equals(it, ignoreCase = true) }
    }

    private fun isAllowedResponseStatus(response: HttpResponse): Boolean {
        val code = response.statusCode().toInt()
        return when (code) {
            200, 302, 500 -> true
            else -> false
        }
    }

    fun checkConfigsChoseBox(responseReceived: HttpResponseReceived): Boolean {

        // 必须开启 startUP 才能继续
        if (!configs.startUP) {
            return false
        }
        // 获取原始请求对象
        val originalRequest = responseReceived.initiatingRequest()
        // 检查 isInScope
        if (configs.isInScope && !originalRequest.isInScope) {
            return false
        }
        // 检查 proxy 和 repeater 条件
        val isProxyConditionMet = configs.proxy && responseReceived.toolSource().isFromTool(ToolType.PROXY)
        val isRepeaterConditionMet = configs.repeater && responseReceived.toolSource().isFromTool(ToolType.REPEATER)
        // 如果选择了 proxy 或 repeater，但对应的条件不满足，则不允许通过
        if ((configs.proxy || configs.repeater) && !(isProxyConditionMet || isRepeaterConditionMet)) {
            return false
        }
        // 如果没有选择 proxy 和 repeater，并且请求来源不是从这两个工具之一，则不允许通过
        if (!(configs.proxy || configs.repeater) &&
            (responseReceived.toolSource().isFromTool(ToolType.PROXY) ||
                    responseReceived.toolSource().isFromTool(ToolType.REPEATER))
        ) return false

        // 如果所有条件都满足，则允许通过
        return true
    }

    fun isAllowedParamsCounts(request: HttpRequest): Boolean {
        val nonCookieParamCount = getNonCookieParameterCount(request)
        return nonCookieParamCount >= 1 && nonCookieParamCount <= configs.maxAllowedParameterCount
    }

    /**
     * 取得请求体中的 JSON 叶子参数（包含数组元素）。
     * 解析失败时返回 null，调用方可回退到 Montoya 自带参数解析。
     */
    private fun getJsonLeafParameters(request: HttpRequest): List<JsonLeafParameter>? {
        if (request.contentType() != ContentType.JSON) return null
        val requestString = request.toString()
        val offset = request.bodyOffset()
        if (offset < 0 || offset > requestString.length) return null
        return JsonBodyParser.parse(requestString.substring(offset))?.leaves
    }

    /**
     * 取得请求中的参数个数，不包含Cookie参数
     */
    fun getNonCookieParameterCount(request: HttpRequest): Int {
        val parameters = request.parameters()
        val nonJsonCount = parameters.count {
            it.type() != HttpParameterType.COOKIE && it.type() != HttpParameterType.JSON
        }
        if (request.contentType() == ContentType.JSON) {
            val jsonCount = getJsonLeafParameters(request)?.size
                ?: parameters.count { it.type() == HttpParameterType.JSON }
            return nonJsonCount + jsonCount
        }
        return nonJsonCount + parameters.count { it.type() == HttpParameterType.JSON }
    }

    /**
     * 取得请求中的参数个数，不包含Cookie参数
     */
    fun getAllowedParamsCounts(request: HttpRequest): Int {
        return getNonCookieParameterCount(request)
    }

    fun calculateParameterHash(originalRequest: HttpRequest): String {
        val baseUrl = originalRequest.url().split('?').first()
        val parts = mutableListOf<String>()
        val isJsonRequest = originalRequest.contentType() == ContentType.JSON
        val montoyaParams = originalRequest.parameters().filterNot { it.type() == HttpParameterType.COOKIE }

        montoyaParams.forEach { parameter ->
            if (isJsonRequest && parameter.type() == HttpParameterType.JSON) return@forEach
            parts.add("$baseUrl|${parameter.name()}|${parameter.type()}")
        }

        if (isJsonRequest) {
            val jsonLeaves = getJsonLeafParameters(originalRequest)
            if (jsonLeaves != null) {
                jsonLeaves.forEach { parts.add("$baseUrl|${it.path}|JSON") }
            } else {
                montoyaParams.filter { it.type() == HttpParameterType.JSON }
                    .forEach { parts.add("$baseUrl|${it.name()}|JSON") }
            }
        }

        return calculateMD5(parts.joinToString("|"))
    }

    /**
     * 计算新旧响应长度的差异
     */
    private fun calculateRespLen(response1: HttpResponse, response2: HttpResponse, ): String {
        val oldSize = response1.bodyToString().length
        val newSize = response2.bodyToString().length
        return when {
            oldSize == newSize -> "same"
            newSize > oldSize -> "+ ${newSize - oldSize}"
            else -> "- ${oldSize - newSize}"
        }
    }

    private val sleepDelayRegex = Regex("""(?i)\b(?:sleep|pg_sleep|dbms_lock\.sleep)\s*\(\s*(\d+(?:\.\d+)?)\s*\)""")
    private val waitforDelayRegex = Regex("""(?i)\bwaitfor\s+delay\s+'(\d+):(\d+):(\d+)'""")

    /**
     * 从 payload 中解析延时类盲注期望的等待时间(ms)
     * 支持 sleep(n) / pg_sleep(n) / dbms_lock.sleep(n) / waitfor delay 'hh:mm:ss'
     */
    fun parseTimeDelayMs(payload: String): Long? {
        sleepDelayRegex.find(payload)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { seconds ->
            return (seconds * 1000).toLong()
        }
        waitforDelayRegex.find(payload)?.let { match ->
            val hours = match.groupValues[1].toLongOrNull() ?: 0
            val minutes = match.groupValues[2].toLongOrNull() ?: 0
            val seconds = match.groupValues[3].toLongOrNull() ?: 0
            return ((hours * 3600 + minutes * 60 + seconds) * 1000)
        }
        return null
    }

    /**
     * 判断响应耗时是否满足延时盲注特征。
     * 结合原始响应耗时作为基线，降低服务端本身较慢造成的误报。
     */
    fun isTimeBasedInjection(payload: String, elapsedMs: Long, baselineMs: Long? = null): Boolean {
        val delayMs = parseTimeDelayMs(payload) ?: return false
        if (delayMs <= 0) return false
        val baseline = (baselineMs ?: 0L).coerceAtLeast(0L)
        val required = maxOf(delayMs * 7 / 10, baseline + delayMs * 5 / 10)
        return elapsedMs >= required
    }

    fun markerTimeStatus(payload: String, requestResponse: HttpRequestResponse): String {
        val elapsedMs = runCatching {
            requestResponse.timingData().get().timeBetweenRequestSentAndEndOfResponse().toMillis()
        }.getOrNull() ?: return ""
        val responseTime = elapsedMs / 1000.0
        if (isTimeBasedInjection(payload, elapsedMs)) {
            println("存在时间注入！ elapsed=${elapsedMs}ms payload=$payload")
            return "🤔 $responseTime"
        }
        return responseTime.toString()
    }


    /**
     * @param httpResponse
     * @param match
     *
     * Providing an MarkedResponse to highlight relevant portions of requests and responses,
     */
    fun setResponseHighlights(httpResponse: HttpResponse, match: String): MutableList<Marker> {
        val highlights: MutableList<Marker> = mutableListOf()
        val response = httpResponse.toString()
        val regex = Regex(match)
        var start = 0
        regex.findAll(response).forEach { matchResult ->
            val matchStart = matchResult.range.first
            val matchEnd = matchResult.range.last + 1 // Make the end exclusive

            val marker = Marker.marker(matchStart, matchEnd)
            highlights.add(marker)
            start = matchEnd
        }
        return highlights
    }


    fun findResponseDifferences(text1: String, text2: String): Triple<String, String, List<Pair<Int, Int>>> {

        val diff1 = StringBuilder()
        val diff2 = StringBuilder()
        val diffLocations = mutableListOf<Pair<Int, Int>>()

        var i = 0
        var j = 0
        var diffStart = -1

        while (i < text1.length || j < text2.length) {
            when {
                i >= text1.length -> {
                    // text2 has extra characters
                    if (diffStart == -1) diffStart = i
                    diff1.append("-")
                    diff2.append(text2[j])
                    j++
                }

                j >= text2.length -> {
                    // text1 has extra characters
                    if (diffStart == -1) diffStart = i
                    diff1.append(text1[i])
                    diff2.append("-")
                    i++
                }

                text1[i] == text2[j] -> {
                    if (diffStart != -1) {
                        diffLocations.add(Pair(diffStart, i))
                        diffStart = -1
                    }
                    diff1.append(text1[i])
                    diff2.append(text2[j])
                    i++
                    j++
                }

                else -> {
                    // Characters are different
                    if (diffStart == -1) diffStart = i
                    diff1.append(text1[i])
                    diff2.append(text2[j])
                    i++
                    j++
                }
            }
        }

        if (diffStart != -1) {
            diffLocations.add(Pair(diffStart, maxOf(text1.length, text2.length)))
        }

        return Triple(diff1.toString(), diff2.toString(), diffLocations)
    }


    fun <T> parameterValueIsInteger(value: T): Boolean {

        return when (value) {
            is Int, is Long -> true
            is String -> value.all { it.isDigit() }
            else -> false
        }
    }

    fun <T> parameterValueIsBoolean(value: T): Boolean {
        return when (value) {
            is Boolean -> true
            is String -> value.equals("true", ignoreCase = true) || value.equals("false", ignoreCase = true)
            else -> false
        }
    }

    /**
     *  对json内的value数据类型检查
     */
    fun jsonValueType(request: HttpRequest, param: ParsedHttpParameter): Any? {

        val requestString = request.toString()
        val startIndex = param.valueOffsets().startIndexInclusive()
        val endIndex = param.valueOffsets().endIndexExclusive()

        // 检查索引是否有效
        if (startIndex < 0 || endIndex > requestString.length || startIndex >= endIndex) {
            println("Invalid offsets for parameter ${param.name()}")
            return null
        }

        val valueString = requestString.substring(startIndex, endIndex).trim()

        val value: Any? = when {
            valueString == "null" -> null
            startIndex > 0 && endIndex < requestString.length &&
                    requestString[startIndex - 1] == '"' &&
                    requestString[endIndex] == '"' -> valueString // 检查是否被双引号包围
            valueString.toIntOrNull() != null -> valueString.toInt()
            else -> valueString
        }

        /** when (value) {
        is Int -> println("Key: ${param.name()}, Value: $value, Type: Int")
        is String -> println("Key: ${param.name()}, Value: $value, Type: String")
        null -> println("Key: ${param.name()}, Value: $value, Type: Null")
        else -> println("Key: ${param.name()}, Value: $value, Type: Unknown")
        }**/
        return when (value) {

            is Int -> Int
            is String -> String
            else -> null
        }

    }

    /**
     * 在HttpRequest的JOSN数据中，将传入参数的值修改为null
     * @return HttpRequest
     */
    fun replaceJsonParameterValueWithNull(request: HttpRequest, parameter: ParsedHttpParameter): HttpRequest {
        var requestAsString = request.toString()
        val originalStart = parameter.valueOffsets().startIndexInclusive()
        val originalEnd = parameter.valueOffsets().endIndexExclusive()
        val isQuoted = isQuotedValue(requestAsString, originalStart, originalEnd)
        when (parameter.type()) {
            HttpParameterType.JSON -> {
                if (isQuoted) {
                    // 对于带引号的值，从引号前开始替换，完全替换掉带引号的值
                    requestAsString = requestAsString.substring(0, originalStart - 1) +
                            "null" +
                            requestAsString.substring(originalEnd + 1)
                } else {
                    // 对于不带引号的值，直接替换值部分
                    requestAsString = requestAsString.substring(0, originalStart) +
                            "null" +
                            requestAsString.substring(originalEnd)
                }
            }

            else -> {
                // 非JSON参数直接替换值部分
                requestAsString = requestAsString.substring(0, originalStart) +
                        "null" +
                        requestAsString.substring(originalEnd)
            }
        }
        return HttpRequest.httpRequest(request.httpService(), requestAsString).withUpdatedContentLength(true)
    }

    fun replaceAllParameterValuesWithNull(request: HttpRequest, parameters: List<ParsedHttpParameter>): HttpRequest {
        val parameterPositions = parameters.map { param ->
            Triple(
                param,
                param.valueOffsets().startIndexInclusive(),
                param.valueOffsets().endIndexExclusive()
            )
        }.sortedByDescending { it.second }

        var requestAsString = request.toString()

        for ((param, originalStart, originalEnd) in parameterPositions) {
            // 检查参数名是否是分页或大小相关参数
            if (isSpecialParameterName(param.name())) {
                continue
            }

            val isQuoted = isQuotedValue(requestAsString, originalStart, originalEnd)
            when (param.type()) {
                HttpParameterType.JSON -> {
                    if (isQuoted) {
                        // 对于带引号的值，从引号前开始替换，完全替换掉带引号的值
                        requestAsString = requestAsString.substring(0, originalStart - 1) +
                                "null" +
                                requestAsString.substring(originalEnd + 1)
                    } else {
                        // 对于不带引号的值，直接替换值部分
                        requestAsString = requestAsString.substring(0, originalStart) +
                                "null" +
                                requestAsString.substring(originalEnd)
                    }
                }

                else -> {
                    // 非JSON参数直接替换值部分
                    requestAsString = requestAsString.substring(0, originalStart) +
                            "null" +
                            requestAsString.substring(originalEnd)
                }
            }
        }

        return HttpRequest.httpRequest(request.httpService(), requestAsString)
            .withUpdatedContentLength(true)
    }

    // 检查值是否被引号包围
    private fun isQuotedValue(requestString: String, start: Int, end: Int): Boolean {
        val beforeChar = if (start > 0) requestString[start - 1] else ' '
        val afterChar = if (end < requestString.length) requestString[end] else ' '
        return beforeChar == '"' && afterChar == '"'
    }

    // （已移至文件末尾的 top-level 函数 isSpecialParameterName）

    fun calculateMD5(input: String): String {
//        val url = requestResponse.request().url().toString()
//        val body = requestResponse.request().body()
//        val inputString = "$url$body"
        val md = MessageDigest.getInstance("MD5")
        val messageDigest = md.digest(input.toByteArray())
        return BigInteger(1, messageDigest).toString(16).padStart(32, '0')
    }

    fun isDuplicate(newHash: String, knownHashes: List<String>): Boolean {
        for (knownHash in knownHashes) {
            if (calculateSimilarity(newHash, knownHash) > 0.9) {
                return true
            }
        }
        return false
    }

    private fun calculateSimilarity(hash1: String, hash2: String): Double {
        require(hash1.length == hash2.length) { "Hash lengths must be equal" }
        var hammingDistance = 0
        for (i in hash1.indices) {
            if (hash1[i] != hash2[i]) {
                hammingDistance++
            }
        }
        return 1.0 - hammingDistance.toDouble() / hash1.length
    }

    /**
     * 查找并标记两个响应之间的差异，返回带标记的HttpRequestResponse
     */
    fun createMarkedRequestResponse(
        originalRequestResponse: HttpRequestResponse,
        newRequestResponse: HttpRequestResponse,
    ): HttpRequestResponse {
        val originalResponse = originalRequestResponse.response().toString()
        val newResponse = newRequestResponse.response().toString()
        val highlights = mutableListOf<Marker>()

        // 查找差异
        var start = 0
        while (start < newResponse.length) {
            // 找到第一个不同的字符位置
            while (start < newResponse.length &&
                start < originalResponse.length &&
                newResponse[start] == originalResponse[start]
            ) {
                start++
            }

            if (start >= newResponse.length) break

            // 找到不同部分的结束位置
            var end = start + 1
            while (end < newResponse.length &&
                (end >= originalResponse.length ||
                        newResponse[end] != originalResponse[end])
            ) {
                end++
            }

            // 添加标记
            if (end > start) {
                highlights.add(Marker.marker(start, end))
            }

            start = end
        }

        // 如果找到差异，创建带标记的请求响应
        return if (highlights.isNotEmpty()) {
            newRequestResponse.withResponseMarkers(highlights)
        } else {
            newRequestResponse
        }
    }

    /**
     * 查找两个响应之间的最大差异部分
     */
    fun findLargestDifference(
        originalResponse: HttpResponse,
        newResponse: HttpResponse,
    ): String? {
        val originalText = originalResponse.body().toString()
        val newText = newResponse.body().toString()
        var largestDiff: String? = null
        var maxLength = 0

        var start = 0
        while (start < newText.length) {
            // 找到第一个不同的字符位置
            while (start < newText.length &&
                start < originalText.length &&
                newText[start] == originalText[start]
            ) {
                start++
            }

            if (start >= newText.length) break

            // 找到不同部分的结束位置
            var end = start + 1
            while (end < newText.length &&
                (end >= originalText.length ||
                        newText[end] != originalText[end])
            ) {
                end++
            }

            // 更新最大差异
            val diffLength = end - start
            if (diffLength > maxLength) {
                maxLength = diffLength
                largestDiff = newText.substring(start, end)
            }

            start = end
        }

        return largestDiff?.dropLast(1)
    }

    /**
     * 在处理响应时使用这个方法来获取差异并标记状态
     */
    fun processResponseWithDifference(
        logs: LogEntry,
        md5: String,
        httpRequestResponse: HttpRequestResponse,
        parameter: String,
        payload: String,
        checkSQL: String?,
    ): Pair<ModifiedLogDataModel, String?> {
        val response = httpRequestResponse.response()
        //取原始response
        val originalRequestResponse = logs.getEntry(md5)?.requestResponse
            ?: return Pair(
                ModifiedLogDataModel(
                    originIndex = md5,
                    parameter = parameter,
                    payload = payload,
                    diff = "Error: Original response not found",
                    status = response.statusCode(),
                    httpRequestResponse = httpRequestResponse,
                    time = markerTimeStatus(payload, httpRequestResponse)
                ),
                null
            )


        // 找出最大的差异部分
//        val diffText = findLargestDifference(
//            originalRequestResponse.response(),
//            httpRequestResponse.response()
//        )

//        val original = Files.readAllLines(File("/Users/javeley/0.txt").toPath())
//        val revised = Files.readAllLines(File("/Users/javeley/1.tx").toPath())


//compute the patch: this is the diffutils part
//        val patch: Patch<Any>? = DiffUtils.diff( originalRequestResponse.response().body().toList(),   httpRequestResponse.response().body().toList())


        val modifiedEntry = ModifiedLogDataModel(
            originIndex = md5,
            parameter = parameter,
            payload = payload,
            diff = if (!checkSQL.isNullOrEmpty()) "Error" else calculateRespLen(
                originalRequestResponse.response(),
                response
            ),
            status = response.statusCode(),
            httpRequestResponse = httpRequestResponse,
            time = markerTimeStatus(payload, httpRequestResponse)
        )

        return Pair(modifiedEntry, "")
    }


}

fun main() {

}

// 检查参数名称是否为特殊参数，如分页或大小相关参数
fun isSpecialParameterName(parameterName: String): Boolean {
    val keywords = listOf(
        "page",
        "num",
        "size",
        "limit"
    )
    return keywords.any { keyword -> parameterName.contains(keyword, ignoreCase = true) }
}

