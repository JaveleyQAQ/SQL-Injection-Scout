package processor.helper.payload

import burp.api.montoya.http.message.ContentType
import burp.api.montoya.http.message.params.HttpParameter
import burp.api.montoya.http.message.params.HttpParameterType
import burp.api.montoya.http.message.params.ParsedHttpParameter
import burp.api.montoya.http.message.requests.HttpRequest
import com.google.gson.JsonParser
import config.Configs
import utils.JsonBodyParser
import utils.JsonLeafParameter
import utils.ParsedJsonBody
import utils.PayloadUpdateMode
import utils.RequestResponseUtils
import utils.appendPayloadToJsonLeaf
import utils.escapeJsonStringContent
import utils.isSpecialParameterName
import utils.replaceAllJsonLeavesWithNull
import utils.replaceJsonLeafWithNull
import utils.withUpdatedContentLength
import utils.withUpdatedParsedParameterValue
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * 一个由 FUZZ 参数生成的请求及其对应的参数名 / payload
 */
data class GeneratedRequest(
    val request: HttpRequest,
    val parameter: String,
    val payload: String
)

object GenerateRequests {
    private val configs = Configs.INSTANCE
    private val requestResponseUtils = RequestResponseUtils()
    private val uniqScannedParameters: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun processRequests(httpRequest: HttpRequest, tmpParametersMD5: String): List<GeneratedRequest> {
        val newRequest = addHiddenParamsToHttpRequest(httpRequest)
        return generateRequestByPayload(newRequest, newRequest.parameters(), configs.payloads)
    }

    private fun addHiddenParamsToHttpRequest(httpRequest: HttpRequest): HttpRequest {
        val hiddenHttpParameters: MutableList<HttpParameter> = mutableListOf()
        val paramsType = when (httpRequest.contentType()) {
            ContentType.JSON -> HttpParameterType.JSON
            ContentType.URL_ENCODED -> HttpParameterType.BODY
            ContentType.XML -> HttpParameterType.XML
//            ContentType.MULTIPART -> HttpParameterType.MULTIPART_ATTRIBUTE
            else -> HttpParameterType.URL
        }
        // JSON 数组根节点无法通过 Burp 的参数接口添加对象字段，直接跳过隐藏参数
        if (httpRequest.contentType() == ContentType.JSON &&
            getRequestBody(httpRequest).trimStart().startsWith("[")
        ) {
            return httpRequest
        }
        configs.hiddenParams.forEach { params ->
            //解决添加隐藏参数与原有参数重复的问题
            if (httpRequest.parameter(params, paramsType) == null) {
                hiddenHttpParameters.add(HttpParameter.parameter(params, generateRandomString(3), paramsType))
            }
        }
        if (hiddenHttpParameters.isEmpty()) return httpRequest
        return httpRequest.withAddedParameters(hiddenHttpParameters)
    }

    /**
     * 生成恶意请求
     */
    private fun generateRequestByPayload(
        request: HttpRequest,
        parameters: List<ParsedHttpParameter>,
        payloads: List<String>,
    ): List<GeneratedRequest> {
        val result = mutableListOf<GeneratedRequest>()

        val contentType = request.contentType()
        val parsedJson: ParsedJsonBody? =
            if (contentType == ContentType.JSON) JsonBodyParser.parse(getRequestBody(request)) else null
        val jsonBody = if (parsedJson != null) getRequestBody(request) else ""
        val jsonLeaves = parsedJson?.leaves ?: emptyList()

        // 当自定义 JSON 解析成功时，JSON 参数由 jsonLeaves 处理，Montoya 的 JSON 参数不再重复处理
        val nonJsonParameters =
            if (parsedJson != null) parameters.filter { it.type() != HttpParameterType.JSON } else parameters
        val totalScanParams = nonJsonParameters.count { it.type() != HttpParameterType.COOKIE } + jsonLeaves.size

        addEmptyJsonRequest(request, parsedJson, result)
        addAllParamsNullRequest(request, nonJsonParameters, parsedJson, jsonLeaves, result)

        // 非 JSON 参数处理
        nonJsonParameters.forEach { parameter ->
            when {
                isParameterShippable(parameter) -> {
                    // Cookie 参数不测试
                }

                isIgnoredParameters(parameter) -> {
                    // 忽略参数
                }

                parameter.type() != HttpParameterType.JSON && configs.nestedJsonParams == parameter.name() -> {
                    processNestedJsonParameter(request, parameter, payloads, result)
                }

                else -> {
                    val parameterFlag = createParameterFlag(request, parameter)
                    if (uniqScannedParameters.add(parameterFlag)) {
                        val currentPayloads: List<String> = preparePayloads(parameter.value(), payloads)
                        currentPayloads.forEach { payload ->
                            val mode =
                                if (payload == "null") PayloadUpdateMode.REPLACE else PayloadUpdateMode.APPEND
                            val newRequest = addPayloadToRequestParam(request, parameter, payload, mode)
                            result.add(GeneratedRequest(newRequest, parameter.name(), payload))
                        }
                        // 插入null到单个参数,如果就一个参数 单独设置会和addAllParamsNullRequest重复
                        if (configs.nullCheck && totalScanParams >= 2) {
                            val req = requestResponseUtils.replaceJsonParameterValueWithNull(request, parameter)
                            result.add(GeneratedRequest(req, parameter.name(), "null"))
                        }
                    }
                }
            }
        }

        // JSON 叶子参数处理（包含数组元素）
        if (parsedJson != null) {
            jsonLeaves.forEach { leaf ->
                if (isIgnoredJsonLeaf(leaf)) return@forEach
                if (isNestedJsonLeaf(leaf)) {
                    processNestedJsonLeaf(request, jsonBody, leaf, payloads, totalScanParams, result)
                } else {
                    processJsonLeaf(request, jsonBody, leaf, payloads, totalScanParams, result)
                }
            }
        }

        return result
    }

    fun cleanData() {
        uniqScannedParameters.clear()
    }

    private fun getRequestBody(request: HttpRequest): String {
        val requestString = request.toString()
        val offset = request.bodyOffset()
        return if (offset in 0..requestString.length) requestString.substring(offset) else ""
    }

    private fun replaceRequestBody(request: HttpRequest, newBody: String): HttpRequest {
        val requestString = request.toString()
        val offset = request.bodyOffset().coerceIn(0, requestString.length)
        return HttpRequest.httpRequest(request.httpService(), requestString.substring(0, offset) + newBody)
            .withUpdatedContentLength(true)
    }

    /**
     * 考虑是否需要 二次处理payload
     * 这里对int 进行-1处理
     */
    private fun preparePayloads(parameterValue: String, originalPayloads: List<String>): List<String> {
        // 备份原始 payloads 的副本，不然每次add都会修改原始payloads
        val mutablePayloads = originalPayloads.toMutableList()
        if (requestResponseUtils.parameterValueIsInteger(parameterValue)) {
            mutablePayloads.add("-1")
        }
        return mutablePayloads
    }

    /**
     * 检测参数位置是否值得跳过
     */
    private fun isParameterShippable(parameter: ParsedHttpParameter): Boolean {
        return parameter.type().name.uppercase() == "COOKIE"
    }

    private fun isIgnoredParameters(parameter: ParsedHttpParameter): Boolean {
        return configs.ignoreParams.contains(parameter.name().lowercase())
    }

    private fun isIgnoredJsonLeaf(leaf: JsonLeafParameter): Boolean {
        val candidates = mutableSetOf(
            leaf.path.lowercase(),
            leaf.keyName.lowercase()
        )
        // 支持忽略数组/嵌套路径中的字段名，例如 a.b[0] -> a / b
        leaf.path.split('.').forEach { segment ->
            val name = segment.substringBefore('[').lowercase()
            if (name.isNotEmpty()) candidates.add(name)
        }
        return configs.ignoreParams.any { ignore ->
            candidates.any { it.equals(ignore, ignoreCase = true) }
        }
    }

    private fun isNestedJsonLeaf(leaf: JsonLeafParameter): Boolean {
        val nestedKey = configs.nestedJsonParams
        if (nestedKey.isBlank() || !leaf.isString) return false
        return leaf.path == nestedKey || leaf.keyName == nestedKey
    }

    /**
     * 创建参数flag，用于扫描去重筛选
     */
    private fun createParameterFlag(request: HttpRequest, parameter: ParsedHttpParameter): String {
        return "${request.path()}||${parameter.name()}||${parameter.type().name}"
    }

    /**
     * 将json请求设置为空json
     */
    private fun addEmptyJsonRequest(
        request: HttpRequest,
        parsedJson: ParsedJsonBody?,
        result: MutableList<GeneratedRequest>
    ) {
        if (configs.nullCheck && request.contentType() == ContentType.JSON && parsedJson?.rootIsObject != false) {
            val emptyRequest = replaceRequestBody(request, "{}")
            result.add(GeneratedRequest(emptyRequest, "{}", "{}"))
        }
    }

    /**
     * 将所有参数值设置为null
     */
    private fun addAllParamsNullRequest(
        request: HttpRequest,
        parameters: List<ParsedHttpParameter>,
        parsedJson: ParsedJsonBody?,
        jsonLeaves: List<JsonLeafParameter>,
        result: MutableList<GeneratedRequest>
    ) {
        if (!configs.nullCheck) return

        var updatedRequest = request
        if (parsedJson != null && jsonLeaves.isNotEmpty()) {
            val body = getRequestBody(request)
            val newBody = replaceAllJsonLeavesWithNull(body, jsonLeaves) { leaf ->
                isSpecialParameterName(leaf.path) || isSpecialParameterName(leaf.keyName)
            }
            if (newBody != body) {
                updatedRequest = replaceRequestBody(updatedRequest, newBody)
            }
        }

        val nullableParameters = parameters.filter { it.type() != HttpParameterType.COOKIE }
        if (nullableParameters.isNotEmpty()) {
            updatedRequest = requestResponseUtils.replaceAllParameterValuesWithNull(updatedRequest, nullableParameters)
                .withUpdatedContentLength(true)
        }

        result.add(GeneratedRequest(updatedRequest, "ALL param", "NULL"))
    }

    /**
     * 处理单个 JSON 叶子参数（支持数组元素）
     */
    private fun processJsonLeaf(
        request: HttpRequest,
        body: String,
        leaf: JsonLeafParameter,
        payloads: List<String>,
        totalScanParams: Int,
        result: MutableList<GeneratedRequest>
    ) {
        val flag = "${request.path()}||${leaf.path}||JSON"
        if (!uniqScannedParameters.add(flag)) return

        val currentPayloads = preparePayloads(leaf.value, payloads)
        currentPayloads.forEach { payload ->
            val newBody = if (payload == "null") {
                replaceJsonLeafWithNull(body, leaf)
            } else {
                appendPayloadToJsonLeaf(body, leaf, payload)
            }
            result.add(GeneratedRequest(replaceRequestBody(request, newBody), leaf.path, payload))
        }

        if (configs.nullCheck && totalScanParams >= 2) {
            val newBody = replaceJsonLeafWithNull(body, leaf)
            result.add(GeneratedRequest(replaceRequestBody(request, newBody), leaf.path, "null"))
        }
    }

    /**
     * 处理嵌套 JSON 字符串参数
     */
    private fun processNestedJsonLeaf(
        request: HttpRequest,
        body: String,
        leaf: JsonLeafParameter,
        payloads: List<String>,
        totalScanParams: Int,
        result: MutableList<GeneratedRequest>
    ) {
        val innerBody = leaf.value
        val innerParsed = JsonBodyParser.parse(innerBody)
        if (innerParsed == null) {
            processJsonLeaf(request, body, leaf, payloads, totalScanParams, result)
            return
        }

        innerParsed.leaves.forEach { innerLeaf ->
            if (isIgnoredJsonLeaf(innerLeaf)) return@forEach
            val displayName = "${leaf.path}->${innerLeaf.path}"
            val flag = "${request.path()}||$displayName||JSON"
            if (!uniqScannedParameters.add(flag)) return@forEach

            val currentPayloads = preparePayloads(innerLeaf.value, payloads)
            currentPayloads.forEach { payload ->
                val mutatedInner = if (payload == "null") {
                    replaceJsonLeafWithNull(innerBody, innerLeaf)
                } else {
                    appendPayloadToJsonLeaf(innerBody, innerLeaf, payload)
                }
                val newBody = body.substring(0, leaf.contentStart) +
                        escapeJsonStringContent(mutatedInner) +
                        body.substring(leaf.contentEnd)
                result.add(GeneratedRequest(replaceRequestBody(request, newBody), displayName, payload))
            }

            if (configs.nullCheck && totalScanParams >= 2) {
                val mutatedInner = replaceJsonLeafWithNull(innerBody, innerLeaf)
                val newBody = body.substring(0, leaf.contentStart) +
                        escapeJsonStringContent(mutatedInner) +
                        body.substring(leaf.contentEnd)
                result.add(GeneratedRequest(replaceRequestBody(request, newBody), displayName, "null"))
            }
        }
    }

    /**
     * 将payload插入参数
     */
    private fun addPayloadToRequestParam(
        request: HttpRequest,
        parameter: ParsedHttpParameter,
        payload: String,
        module: PayloadUpdateMode
    ): HttpRequest {
        return when (parameter.type()) {
            HttpParameterType.JSON -> {
                request.withUpdatedParsedParameterValue(
                    parameter,
                    payload.replace("\"", "%22", true).replace("#", "%23", true),
                    module
                ).withUpdatedContentLength(true)
            }

            else ->
                request.withUpdatedParsedParameterValue(
                    parameter,
                    payload.replace("\"", "%22", true).replace("#", "%23", true).replace(" ", "%20", true),
//                    api.utilities().urlUtils().encode(payload),
                    module
                ).withUpdatedContentLength(true)
        }
    }

    private fun generateRandomString(length: Int): String {
        val allowedChars = ('a'..'z') + ('A'..'Z') + ('0'..'9')
        return (1..length)
            .map { allowedChars.random() }
            .joinToString("")
    }

    private fun generateRandomNumber(length: Int): String {
        val allowedDigits = ('0'..'9')
        return (1..length)
            .map { allowedDigits.random() }
            .joinToString("")
    }

    /**
     * 嵌套json解析（用于非 JSON 内容类型中值为 JSON 字符串的参数）
     */
    private fun processNestedJsonParameter(
        request: HttpRequest,
        parameter: ParsedHttpParameter,
        payloads: List<String>,
        result: MutableList<GeneratedRequest>
    ) {
        try {
            val rawParamValue = parameter.value().trim()
            if (!rawParamValue.startsWith("{")) return

            // 如果原始值里是 {\"title\":\"...}，需要把它变成 {"title":"...} 解析
            val cleanJsonString = rawParamValue.replace("\\\"", "\"")
            val jsonElement = JsonParser.parseString(cleanJsonString)

            if (jsonElement.isJsonObject) {
                val jsonObject = jsonElement.asJsonObject

                jsonObject.entrySet().forEach { entry ->
                    val nestedKey = entry.key
                    val nestedValueElement = entry.value

                    if (nestedValueElement.isJsonPrimitive) {
                        val originalNestedValue = nestedValueElement.asString
                        val nestedPayloads = preparePayloads(originalNestedValue, payloads)

                        nestedPayloads.forEach { payload ->
                            // 基于清洗后的 JSON 结构克隆
                            val mutableJsonObject = JsonParser.parseString(cleanJsonString).asJsonObject

                            if (payload == "null") {
                                mutableJsonObject.add(nestedKey, com.google.gson.JsonNull.INSTANCE)
                            } else {
                                val newValue = originalNestedValue + payload
                                mutableJsonObject.addProperty(nestedKey, newValue)
                            }

                            // 4. 关键修复：重新转义
                            val finalPayloadString = mutableJsonObject.toString().replace("\"", "\\\"")
                            val newRequest = request.withUpdatedParsedParameterValue(
                                parameter,
                                finalPayloadString,
                                PayloadUpdateMode.REPLACE
                            ).withUpdatedContentLength(true)

                            result.add(
                                GeneratedRequest(newRequest, "${parameter.name()}->$nestedKey", payload)
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            println("Nested JSON process failed for ${parameter.name()}: ${e.message}")
        }
    }
}
