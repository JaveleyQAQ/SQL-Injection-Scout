package processor.http

import burp.api.montoya.MontoyaApi
import burp.api.montoya.http.handler.*
import burp.api.montoya.http.message.HttpRequestResponse
import burp.api.montoya.scanner.audit.issues.AuditIssue
import burp.api.montoya.scanner.audit.issues.AuditIssueConfidence
import burp.api.montoya.scanner.audit.issues.AuditIssueSeverity
import com.github.difflib.DiffUtils
import com.nickcoblentz.montoya.sendRequestWithUpdatedContentLength
import config.Configs
import config.ExecutorManager
import kotlinx.coroutines.*
import model.logentry.LogEntry
import model.logentry.ModifiedLogDataModel
import model.logentry.ModifiedLogEntry
import processor.helper.payload.GenerateRequests
import processor.helper.payload.GeneratedRequest
import utils.RequestResponseUtils
import java.awt.Color
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class HttpInterceptor(
    private val logs: LogEntry,
    private val api: MontoyaApi,
    private val modifiedLog: ModifiedLogEntry,
    private val onVulnerabilityDetected: () -> Unit = {}
) : HttpHandler {

    private val executorService = ExecutorManager.get().executorService
    private val configs = Configs.INSTANCE
    private val requestResponseUtils = RequestResponseUtils()

    // 记录已上报到 Burp Dashboard 的 (请求MD5, 参数名)，避免同一参数重复产生 Issue
    private val reportedSqlErrorIssues: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val output = api.logging()
    private val requestTimeout = 60000L // 60秒超时

    // 4. 优化：类级别的协程作用域，避免反复创建
    // SupervisorJob 确保一个子任务失败不会导致整个 Scope 取消
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private inline fun <T> safeExecute(block: () -> T): T? = try {
        block()
    } catch (e: Exception) {
        output.logToError("Unexpected error in ${Thread.currentThread().name}: ${e.message}", e)
        null
    }

    override fun handleHttpRequestToBeSent(p0: HttpRequestToBeSent?): RequestToBeSentAction {
        return RequestToBeSentAction.continueWith(p0)
    }

    override fun handleHttpResponseReceived(response: HttpResponseReceived): ResponseReceivedAction {
        // 使用 Burp 的线程池或自定义线程池处理耗时任务，避免阻塞 HTTP 处理流
        executorService.submit {
            if (!requestResponseUtils.checkConfigsChoseBox(response)) return@submit

            val originalRequestResponse = HttpRequestResponse.httpRequestResponse(
                response.initiatingRequest(), response
            )

            safeExecute { processHttpHandler(originalRequestResponse) }
        }
        return ResponseReceivedAction.continueWith(response)
    }

    fun processHttpHandler(httpRequestResponse: HttpRequestResponse) {
        val originalRequest = httpRequestResponse.request()
        val tmpParametersMD5 = requestResponseUtils.calculateParameterHash(originalRequest)

        if (!requestResponseUtils.isRequestAllowed(logs, output, tmpParametersMD5, httpRequestResponse)) return

        // 添加到主日志
        val logIndex = logs.add(tmpParametersMD5, httpRequestResponse)

        if (logIndex >= 0) {
            val parametersCount = requestResponseUtils.getNonCookieParameterCount(originalRequest)
            try {
                // 生成 Fuzz 请求
                val generatedRequests = GenerateRequests.processRequests(originalRequest, tmpParametersMD5)

                output.logToOutput(
                    "[+] Scanning: ${originalRequest.url().split('?').first()} " +
                            "| Params: $parametersCount | Requests: ${generatedRequests.size}"
                )

                modifiedLog.addExpectedEntriesForMD5(tmpParametersMD5, generatedRequests.size)
                if (generatedRequests.isNotEmpty()) {
                    scheduleRequests(generatedRequests, tmpParametersMD5)
                }
            } catch (e: Exception) {
                output.logToError("Failed to generate scan requests: ${e.message}", e)
                // 即使生成阶段失败也要结束该条目的扫描状态，避免永远显示 Scanning
                modifiedLog.addExpectedEntriesForMD5(tmpParametersMD5, 0)
            }
        }
    }

    private fun scheduleRequests(newRequests: List<GeneratedRequest>, parameterHash: String) {
        // 动态批次大小：每 50ms 发送一个请求作为基准，限制在 3-10 之间
        val batchSize = (configs.fixedIntervalTime / 50).coerceIn(3, 10).toInt()

        newRequests.chunked(batchSize).forEachIndexed { batchIndex, batch ->
            scope.launch {
                val baseDelay = batchIndex * configs.fixedIntervalTime
                val jitter = if (configs.randomCheckTimer >= 2) {
                    val from = (configs.randomCheckTimer / 4).coerceAtLeast(0L)
                    val until = (configs.randomCheckTimer / 2).coerceAtLeast(from + 1)
                    Random.nextLong(from, until)
                } else {
                    0L
                }
                val totalDelay = baseDelay + jitter

                // 挂起直到延迟结束，不阻塞线程
                delay(totalDelay)

                // 并发发送当前批次
                batch.forEach { generated ->
                    launch {
                        try {
                            withTimeout(requestTimeout) {
                                // 发送请求
                                val response = api.http().sendRequestWithUpdatedContentLength(generated.request)
                                processResponse(parameterHash, response, generated.parameter, generated.payload)
                            }
                        } catch (e: TimeoutCancellationException) {
                            output.logToError("[-] Request timeout: ${generated.request.url()}")
                        } catch (e: Exception) {
                            output.logToError("[-] Request failed: ${generated.request.url()} - ${e.message}")
                        } finally {
                            // 无论成功、失败、超时都回报一次完成，避免计数永远不归零
                            modifiedLog.onTaskCompleted(parameterHash)
                        }
                    }
                }
            }
        }
    }

    /**
     * 对修改后的响应做处理
     */
    private fun processResponse(
        md5: String,
        httpRequestResponse: HttpRequestResponse,
        parameter: String,
        payload: String
    ) {
        val response = httpRequestResponse.response() ?: run {
            output.logToError("[-] Empty response for parameter [$parameter] payload [$payload]")
            return
        }
        val originalRequestResponse = logs.getEntry(md5)?.requestResponse ?: return
        val originalResponse = originalRequestResponse.response() ?: return

        val responseBodyStr = response.bodyToString()
        val originalBodyStr = originalResponse.bodyToString()

        //检查 SQL 错误 (直接使用 String 匹配)
        val checkBoring = requestResponseUtils.checkBoringWordInResponse(response)
        if (!checkBoring.isNullOrEmpty()) {
            modifiedLog.addModifiedEntry(
                md5, ModifiedLogDataModel(
                    md5, parameter, payload,
                    "match boring", response.statusCode(), false, httpRequestResponse, "0"
                ),
                checkBoring
            )
            return
        }

        // 基线响应中已存在的 SQL 错误特征不应被误判为 payload 触发
        val originalCheckSQL = requestResponseUtils.checkErrorSQLException(originalBodyStr)
        var checkSQL = requestResponseUtils.checkErrorSQLException(responseBodyStr)
        if (!originalCheckSQL.isNullOrEmpty() && checkSQL == originalCheckSQL) {
            checkSQL = ""
        }

        // 使用处理响应, 并计算model信息
        var (modifiedEntry, diffText) = requestResponseUtils.processResponseWithDifference(
            logs, md5, httpRequestResponse, parameter, payload, checkSQL
        )

        val originalBodyList = originalResponse.bodyToString().lines().take(1000)
        val revisedBodyList = responseBodyStr.lines().take(1000)

        // 只有当内容前1000行不同时才计算 Diff
        if (originalBodyList != revisedBodyList) {
            try {
                val diffs = DiffUtils.diff(originalBodyList, revisedBodyList).deltas
                diffText = when {
                    diffs.isNotEmpty() -> {
                        val line = diffs[0].target.lines.getOrElse(0) { "" }
                        line.trim()
                    }

                    else -> ""
                }
            } catch (e: Exception) {
                diffText = "Diff Error"
            }
        }

        val responseTimeMs = runCatching {
            httpRequestResponse.timingData().get().timeBetweenRequestSentAndEndOfResponse().toMillis()
        }.getOrNull()
        val baselineTimeMs = runCatching {
            originalRequestResponse.timingData().get().timeBetweenRequestSentAndEndOfResponse().toMillis()
        }.getOrNull()
        val isTimeBased = responseTimeMs != null &&
                requestResponseUtils.isTimeBasedInjection(payload, responseTimeMs, baselineTimeMs)

        // 部分参数设置为 null时， 302/401状态存在差异时候 有趣的/绿色的
        if (payload == "null" && modifiedEntry.status.toString() != "200") {
            modifiedEntry.color = listOf(Color.LIGHT_GRAY, null)
        }

        // 若存在 SQL 匹配项，则标记为红色并记录
        if (!checkSQL.isNullOrEmpty()) {
            output.logToOutput("[+] ${httpRequestResponse.request().url()}] parameter [$parameter] using payload [$payload] match response [$checkSQL] ✅")
            logs.setVulnerability(md5, true)
            modifiedEntry.vulnerability = true
            modifiedEntry.color = listOf(Color.RED, null)
            diffText = checkSQL
            reportSqlErrorIssue(md5, httpRequestResponse, parameter, payload, checkSQL)
            safeExecute { onVulnerabilityDetected() }
        } else if (isTimeBased) {
            output.logToOutput("[+] ${httpRequestResponse.request().url()}] parameter [$parameter] using payload [$payload] detect time-based SQL injection (${responseTimeMs}ms) ✅")
            logs.setVulnerability(md5, true)
            modifiedEntry.vulnerability = true
            modifiedEntry.color = listOf(Color.RED, null)
            modifiedEntry.diff = "Time"
            diffText = "Time"
            safeExecute { onVulnerabilityDetected() }
        }

        modifiedLog.addModifiedEntry(md5, modifiedEntry, diffText)
    }

    /**
     * 将检测到的 SQL 错误作为 Issue 上报到 Burp Suite 的 Dashboard（Issue activity）
     */
    private fun reportSqlErrorIssue(
        md5: String,
        httpRequestResponse: HttpRequestResponse,
        parameter: String,
        payload: String,
        sqlErrorRule: String
    ) {
        val reportKey = "$md5|$parameter"
        if (!reportedSqlErrorIssues.add(reportKey)) return

        safeExecute {
            val request = httpRequestResponse.request()
            val escapedParameter = escapeHtml(parameter)
            val escapedPayload = escapeHtml(payload)
            val escapedRule = escapeHtml(sqlErrorRule)

            val issue = AuditIssue.auditIssue(
                "SQL-Injection-Scout - SQL error in parameter $parameter",
                """
                    <p>A SQL error was detected in the response after fuzzing the parameter <b>$escapedParameter</b>.</p>
                    <ul>
                        <li>Parameter: <b>$escapedParameter</b></li>
                        <li>Payload: <code>$escapedPayload</code></li>
                        <li>Matched SQL error pattern: <code>$escapedRule</code></li>
                    </ul>
                """.trimIndent(),
                "Use parameterized queries (prepared statements) instead of concatenating user input into SQL statements, and validate all input on the server side.",
                request.url(),
                AuditIssueSeverity.HIGH,
                AuditIssueConfidence.FIRM,
                "SQL error messages in responses can indicate that user-supplied input is being included in SQL queries without proper sanitization, which may allow SQL injection.",
                "Eliminate SQL injection by using parameterized queries, validating input, and avoiding detailed database error messages in responses.",
                AuditIssueSeverity.HIGH,
                httpRequestResponse
            )
            api.siteMap().add(issue)
            output.logToOutput("[+] Reported SQL error issue to Burp Dashboard: parameter [$parameter] URL [${request.url()}]")
            true
        }
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
