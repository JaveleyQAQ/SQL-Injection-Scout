package tests

import burp.api.montoya.MontoyaApi
import burp.api.montoya.core.ByteArray
import burp.api.montoya.http.message.HttpRequestResponse
import burp.api.montoya.http.message.MimeType
import burp.api.montoya.http.message.requests.HttpRequest
import burp.api.montoya.http.message.responses.HttpResponse
import burp.api.montoya.logging.Logging
import burp.api.montoya.persistence.Persistence
import burp.api.montoya.persistence.Preferences
import burp.api.montoya.repeater.Repeater
import burp.api.montoya.ui.Theme
import burp.api.montoya.ui.UserInterface
import burp.api.montoya.ui.editor.HttpRequestEditor
import burp.api.montoya.ui.editor.HttpResponseEditor
import config.DataPersistence
import model.logentry.LogEntry
import model.logentry.ModifiedLogDataModel
import model.logentry.ModifiedLogEntry
import processor.helper.color.ColorManager
import processor.helper.color.ColorSortHelper
import processor.helper.color.ModifiedEntrySortHelper
import processor.http.HttpInterceptor
import ui.components.LogViewPanel
import ui.components.ModifiedLogTable
import ui.theme.BurpSectionHeader
import ui.theme.BurpTheme
import ui.theme.PillCellRenderer
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.Font
import java.lang.reflect.Proxy
import javax.swing.JPanel
import javax.swing.JTable
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BurpUiRefactorTest {

    @AfterTest
    fun resetThemeOverride() {
        BurpTheme.forceDarkOverride = null
    }

    @Test
    fun `color sort priority treats soft critical red as priority zero`() {
        assertEquals(0, ColorSortHelper.getColorPriority(Color.RED))
        assertEquals(0, ColorSortHelper.getColorPriority(Color(255, 100, 100)))
        assertEquals(1, ColorSortHelper.getColorPriority(Color.ORANGE))
        assertEquals(2, ColorSortHelper.getColorPriority(Color.YELLOW))
        assertEquals(3, ColorSortHelper.getColorPriority(Color.GREEN))
        assertEquals(99, ColorSortHelper.getColorPriority(Color.LIGHT_GRAY))
        assertEquals(99, ColorSortHelper.getColorPriority(null))
    }

    @Test
    fun `modified entry sort places ColorManager SQL error entries first`() {
        val dummyReqResp = fakeRequestResponse("GET", "example.com", "/item?id=1", 200, "ok")
        val errorColors = ColorManager.determineColor("Error", 3, 500, 1)
        val interestingColors = ColorManager.determineColor("+ 150", 3, 200, 1)
        val warningColors = ColorManager.determineColor("other", 3, 500, 1)
        val ignoredColors = ColorManager.determineColor("same", 3, 200, 5)

        val entries = mutableListOf(
            ModifiedLogDataModel("m1", "a", "'", "same", 200, false, dummyReqResp, "0.1", color = ignoredColors),
            ModifiedLogDataModel("m1", "b", "'", "+ 150", 200, false, dummyReqResp, "0.2", color = interestingColors),
            ModifiedLogDataModel("m1", "c", "'", "other", 500, false, dummyReqResp, "0.3", color = warningColors),
            ModifiedLogDataModel("m1", "d", "'\"%df", "Error", 500, true, dummyReqResp, "0.4", color = errorColors)
        )

        ModifiedEntrySortHelper.sortByColor(entries)

        assertEquals(listOf("d", "c", "b", "a"), entries.map { it.parameter })
    }

    @Test
    fun `theme detects light vs dark luminance and provides burp 2026 accent tokens`() {
        assertTrue(BurpTheme.isDarkColor(Color(0x2B, 0x2D, 0x30)))
        assertFalse(BurpTheme.isDarkColor(Color(0xF5, 0xF6, 0xF7)))

        BurpTheme.forceDarkOverride = false
        assertEquals(Color(0xC6, 0x5D, 0x28), BurpTheme.accent())
        val lightCrit = BurpTheme.severityColors(BurpTheme.Severity.CRITICAL)

        BurpTheme.forceDarkOverride = true
        assertEquals(Color(0xDE, 0x6B, 0x35), BurpTheme.accent())
        val darkCrit = BurpTheme.severityColors(BurpTheme.Severity.CRITICAL)

        assertTrue(lightCrit.rowTint != darkCrit.rowTint)
        assertTrue(lightCrit.pillBg != darkCrit.pillBg)
    }

    @Test
    fun `theme classifies modified entry severities accurately`() {
        assertEquals(
            BurpTheme.Severity.CRITICAL,
            BurpTheme.classifyModifiedSeverity(Color(255, 100, 100), false, "Error")
        )
        assertEquals(
            BurpTheme.Severity.CRITICAL,
            BurpTheme.classifyModifiedSeverity(Color.RED, true, "Time")
        )
        assertEquals(
            BurpTheme.Severity.WARNING,
            BurpTheme.classifyModifiedSeverity(Color.ORANGE, false, "other")
        )
        assertEquals(
            BurpTheme.Severity.WARNING,
            BurpTheme.classifyModifiedSeverity(Color.YELLOW, false, "+ 20")
        )
        assertEquals(
            BurpTheme.Severity.INTERESTING,
            BurpTheme.classifyModifiedSeverity(Color.GREEN, false, "+ 1524")
        )
        assertEquals(
            BurpTheme.Severity.MUTED,
            BurpTheme.classifyModifiedSeverity(Color.LIGHT_GRAY, false, "same")
        )
    }

    @Test
    fun `log and modified table models expose standardized headers and one-based indices`() {
        val api = fakeMontoyaApi()
        val logs = LogEntry(api)
        val modified = ModifiedLogEntry(logs)

        assertEquals(
            listOf("#", "Method", "Host", "Path", "Status", "Length", "MIME", "Flag"),
            (0 until logs.columnCount).map { logs.getColumnName(it) }
        )
        assertEquals(
            listOf("#", "Parameter", "Payload", "Diff", "Status", "Time"),
            (0 until modified.columnCount).map { modified.getColumnName(it) }
        )

        val rr = fakeRequestResponse("GET", "target.local", "/product?id=1", 200, "hello")
        logs.add("md5-1", rr)
        assertEquals(1, logs.getValueAt(0, 0))
        assertEquals("GET", logs.getValueAt(0, 1))
        assertEquals("target.local", logs.getValueAt(0, 2))
        assertEquals("/product?id=1", logs.getValueAt(0, 3))
        assertEquals(200, logs.getValueAt(0, 4))
        assertEquals(5, logs.getValueAt(0, 5))
        assertEquals(LogEntry.FLAG_SCANNING, logs.getValueAt(0, 7))

        logs.setIsChecked("md5-1", true)
        assertEquals(LogEntry.FLAG_CLEAN, logs.getValueAt(0, 7))

        logs.getEntry("md5-1")!!.interesting = true
        assertEquals(LogEntry.FLAG_INTERESTING, logs.getValueAt(0, 7))

        logs.setVulnerability("md5-1", true)
        assertEquals(LogEntry.FLAG_SQL_ERROR, logs.getValueAt(0, 7))

        modified.addModifiedEntry(
            "md5-1",
            ModifiedLogDataModel("md5-1", "id", "'", "Error", 500, true, rr, "0.25", color = listOf(Color.RED, null)),
            "SQL syntax"
        )
        modified.setCurrentEntry("md5-1")
        assertEquals(1, modified.getValueAt(0, 0))
        assertEquals("id", modified.getValueAt(0, 1))
        assertEquals("'", modified.getValueAt(0, 2))
        assertEquals("Error", modified.getValueAt(0, 3))

        modified.removeEntry("md5-1")
        assertEquals(0, modified.rowCount)
    }

    @Test
    fun `log view panel builds cleanly and survives light and dark theme updates`() {
        val api = fakeMontoyaApi()
        val dataPersistence = DataPersistence(api)
        val logs = LogEntry(api)
        val modified = ModifiedLogEntry(logs)
        val interceptor = HttpInterceptor(logs, api, modified)
        val panel = LogViewPanel(api, logs, modified, interceptor, dataPersistence)

        var builtComponent: Component? = null
        SwingUtilities.invokeAndWait {
            BurpTheme.forceDarkOverride = false
            builtComponent = panel.buildUI()
            assertNotNull(builtComponent)

            // Simulate live Burp Dark theme switch
            BurpTheme.forceDarkOverride = true
            SwingUtilities.updateComponentTreeUI(builtComponent!!)
        }
        assertNotNull(builtComponent)
    }

    @Test
    fun `compact layout removes section headers, tightens bars and fonts, and prioritizes Path width`() {
        val api = fakeMontoyaApi()
        val dataPersistence = DataPersistence(api)
        val logs = LogEntry(api)
        val modified = ModifiedLogEntry(logs)
        val interceptor = HttpInterceptor(logs, api, modified)
        val panel = LogViewPanel(api, logs, modified, interceptor, dataPersistence)

        SwingUtilities.invokeAndWait {
            BurpTheme.forceDarkOverride = false
            val root = panel.buildUI()
            val all = collectDescendants(root)

            // 1. No redundant table section headers in the hierarchy
            assertTrue(all.none { it is BurpSectionHeader }, "Table section headers should be removed")

            // 2. Compact horizontal bar heights
            val topNav = all.firstOrNull { it.name == "topNavigationStrip" }
            val filterBar = all.firstOrNull { it.name == "filterToolbar" }
            val inspectorBar = all.firstOrNull { it.name == "inspectorContextBar" }
            assertNotNull(topNav)
            assertNotNull(filterBar)
            assertNotNull(inspectorBar)
            assertTrue(topNav.preferredSize.height in 28..30, "Top nav height should be 28-30px")
            assertEquals(28, filterBar.preferredSize.height, "Filter bar height should be 28px")
            assertTrue(inspectorBar.preferredSize.height in 23..24, "Inspector bar height should be 23-24px")

            // 3. Compact typography & table row/header heights
            assertEquals(11.5f, BurpTheme.uiFont().size2D, 0.01f)
            assertEquals(10.5f, BurpTheme.monoFont().size2D, 0.01f)

            val mainTable = all.firstOrNull { it.name == "mainLogTable" } as? JTable
            val fuzzTable = all.firstOrNull { it.name == "modifiedLogTable" } as? ModifiedLogTable
            assertNotNull(mainTable)
            assertNotNull(fuzzTable)
            assertTrue(mainTable.rowHeight in 22..23)
            assertTrue(fuzzTable.rowHeight in 22..23)
            assertTrue(mainTable.tableHeader.preferredSize.height in 23..24)
            assertTrue(fuzzTable.tableHeader.preferredSize.height in 23..24)

            // 4. Main table Method & Flag do NOT use PillCellRenderer; Fuzz Diff STILL uses PillCellRenderer
            assertFalse(mainTable.columnModel.getColumn(1).cellRenderer is PillCellRenderer, "Method should be plain text")
            assertFalse(mainTable.columnModel.getColumn(7).cellRenderer is PillCellRenderer, "Flag should be plain text")
            assertTrue(fuzzTable.columnModel.getColumn(3).cellRenderer is PillCellRenderer, "Fuzz Diff keeps pill badge")

            // 5. Main table column proportions give dominant width to Path
            val cm = mainTable.columnModel
            assertEquals(Triple(28, 34, 46), Triple(cm.getColumn(0).minWidth, cm.getColumn(0).preferredWidth, cm.getColumn(0).maxWidth))
            assertEquals(Triple(42, 50, 62), Triple(cm.getColumn(1).minWidth, cm.getColumn(1).preferredWidth, cm.getColumn(1).maxWidth))
            assertEquals(Triple(85, 125, 185), Triple(cm.getColumn(2).minWidth, cm.getColumn(2).preferredWidth, cm.getColumn(2).maxWidth))
            assertEquals(Triple(200, 480, Int.MAX_VALUE), Triple(cm.getColumn(3).minWidth, cm.getColumn(3).preferredWidth, cm.getColumn(3).maxWidth))
            assertEquals(Triple(40, 46, 58), Triple(cm.getColumn(4).minWidth, cm.getColumn(4).preferredWidth, cm.getColumn(4).maxWidth))
            assertEquals(Triple(48, 58, 76), Triple(cm.getColumn(5).minWidth, cm.getColumn(5).preferredWidth, cm.getColumn(5).maxWidth))
            assertEquals(Triple(44, 54, 72), Triple(cm.getColumn(6).minWidth, cm.getColumn(6).preferredWidth, cm.getColumn(6).maxWidth))
            assertEquals(Triple(64, 78, 98), Triple(cm.getColumn(7).minWidth, cm.getColumn(7).preferredWidth, cm.getColumn(7).maxWidth))

            // Path preferred width exceeds the sum of every other short column
            val otherPrefSum = (0 until cm.columnCount).filter { it != 3 }.sumOf { cm.getColumn(it).preferredWidth }
            assertTrue(cm.getColumn(3).preferredWidth > otherPrefSum, "Path should have dominant width over other columns")

            // Fuzz table keeps #, Status, Time compact and lets Payload absorb width
            val fcm = fuzzTable.columnModel
            assertTrue(fcm.getColumn(0).maxWidth <= 48)
            assertTrue(fcm.getColumn(4).maxWidth <= 64)
            assertTrue(fcm.getColumn(5).maxWidth <= 72)
            assertEquals(Int.MAX_VALUE, fcm.getColumn(2).maxWidth)
        }
    }

    private fun collectDescendants(root: Component): List<Component> {
        val result = mutableListOf(root)
        if (root is Container) {
            for (child in root.components) {
                result.addAll(collectDescendants(child))
            }
        }
        return result
    }

    // --- Minimal In-Memory Montoya API Proxies for Headless Unit Testing ---

    private fun fakeMontoyaApi(): MontoyaApi {
        val prefStore = mutableMapOf<String, Any?>()
        val prefs = Proxy.newProxyInstance(
            Preferences::class.java.classLoader,
            arrayOf(Preferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getString" -> prefStore[args[0] as String] as? String
                "setString" -> { prefStore[args[0] as String] = args[1]; null }
                "getBoolean" -> prefStore[args[0] as String] as? Boolean
                "setBoolean" -> { prefStore[args[0] as String] = args[1]; null }
                "getInteger" -> prefStore[args[0] as String] as? Int
                "setInteger" -> { prefStore[args[0] as String] = args[1]; null }
                "getLong" -> prefStore[args[0] as String] as? Long
                "setLong" -> { prefStore[args[0] as String] = args[1]; null }
                else -> null
            }
        } as Preferences

        val persistence = Proxy.newProxyInstance(
            Persistence::class.java.classLoader,
            arrayOf(Persistence::class.java)
        ) { _, method, _ ->
            if (method.name == "preferences") prefs else null
        } as Persistence

        val logging = Proxy.newProxyInstance(
            Logging::class.java.classLoader,
            arrayOf(Logging::class.java)
        ) { _, _, _ -> null } as Logging

        val repeater = Proxy.newProxyInstance(
            Repeater::class.java.classLoader,
            arrayOf(Repeater::class.java)
        ) { _, _, _ -> null } as Repeater

        val userInterface = Proxy.newProxyInstance(
            UserInterface::class.java.classLoader,
            arrayOf(UserInterface::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "createHttpRequestEditor" -> fakeRequestEditor()
                "createHttpResponseEditor" -> fakeResponseEditor()
                "applyThemeToComponent" -> null
                "currentTheme" -> Theme.LIGHT
                "currentDisplayFont" -> Font(Font.SANS_SERIF, Font.PLAIN, 13)
                "currentEditorFont" -> Font(Font.MONOSPACED, Font.PLAIN, 12)
                else -> null
            }
        } as UserInterface

        return Proxy.newProxyInstance(
            MontoyaApi::class.java.classLoader,
            arrayOf(MontoyaApi::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "persistence" -> persistence
                "logging" -> logging
                "userInterface" -> userInterface
                "repeater" -> repeater
                else -> null
            }
        } as MontoyaApi
    }

    private fun fakeRequestEditor(): HttpRequestEditor {
        var current: HttpRequest? = null
        val panel = JPanel()
        return Proxy.newProxyInstance(
            HttpRequestEditor::class.java.classLoader,
            arrayOf(HttpRequestEditor::class.java)
        ) { _, method, args ->
            when (method.name) {
                "uiComponent" -> panel
                "getRequest" -> current
                "setRequest" -> { current = args?.getOrNull(0) as? HttpRequest; null }
                "setSearchExpression" -> null
                "isModified" -> false
                "caretPosition" -> 0
                else -> null
            }
        } as HttpRequestEditor
    }

    private fun fakeResponseEditor(): HttpResponseEditor {
        var current: HttpResponse? = null
        val panel = JPanel()
        return Proxy.newProxyInstance(
            HttpResponseEditor::class.java.classLoader,
            arrayOf(HttpResponseEditor::class.java)
        ) { _, method, args ->
            when (method.name) {
                "uiComponent" -> panel
                "getResponse" -> current
                "setResponse" -> { current = args?.getOrNull(0) as? HttpResponse; null }
                "setSearchExpression" -> null
                "isModified" -> false
                "caretPosition" -> 0
                else -> null
            }
        } as HttpResponseEditor
    }

    private fun fakeRequestResponse(
        method: String,
        host: String,
        path: String,
        status: Short,
        bodyText: String
    ): HttpRequestResponse {
        val bodyBytes = bodyText.toByteArray()
        val byteArray = Proxy.newProxyInstance(
            ByteArray::class.java.classLoader,
            arrayOf(ByteArray::class.java)
        ) { _, m, _ ->
            when (m.name) {
                "getBytes" -> bodyBytes
                "length" -> bodyBytes.size
                "toString" -> bodyText
                else -> null
            }
        } as ByteArray

        val request = Proxy.newProxyInstance(
            HttpRequest::class.java.classLoader,
            arrayOf(HttpRequest::class.java)
        ) { _, m, args ->
            when (m.name) {
                "method" -> method
                "headerValue" -> if (args?.getOrNull(0) == "Host") host else null
                "path" -> path
                "url" -> "https://$host$path"
                "toString" -> "$method $path HTTP/1.1\r\nHost: $host\r\n\r\n"
                else -> null
            }
        } as HttpRequest

        val response = Proxy.newProxyInstance(
            HttpResponse::class.java.classLoader,
            arrayOf(HttpResponse::class.java)
        ) { _, m, _ ->
            when (m.name) {
                "statusCode" -> status
                "body" -> byteArray
                "bodyToString" -> bodyText
                "mimeType" -> MimeType.HTML
                "toString" -> "HTTP/1.1 $status OK\r\n\r\n$bodyText"
                else -> null
            }
        } as HttpResponse

        return Proxy.newProxyInstance(
            HttpRequestResponse::class.java.classLoader,
            arrayOf(HttpRequestResponse::class.java)
        ) { proxy, m, args ->
            when (m.name) {
                "request" -> request
                "response" -> response
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                "toString" -> "FakeHttpRequestResponse($method $path)"
                else -> null
            }
        } as HttpRequestResponse
    }
}
