package ui.components

import burp.api.montoya.MontoyaApi
import burp.api.montoya.http.message.requests.HttpRequest
import burp.api.montoya.http.message.responses.HttpResponse
import burp.api.montoya.ui.editor.EditorOptions
import burp.api.montoya.ui.editor.HttpRequestEditor
import burp.api.montoya.ui.editor.HttpResponseEditor
import config.DataPersistence
import model.logentry.LogEntry
import model.logentry.LogEntryModel
import model.logentry.ModifiedLogDataModel
import model.logentry.ModifiedLogEntry
import processor.helper.payload.GenerateRequests
import processor.http.HttpInterceptor
import ui.theme.*
import java.awt.*
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.text.NumberFormat
import javax.swing.*
import javax.swing.border.EmptyBorder
import javax.swing.event.TableModelListener
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.table.TableRowSorter

class LogViewPanel(
    val api: MontoyaApi,
    private val logs: LogEntry,
    private val modifiedLog: ModifiedLogEntry,
    private val httpInterceptor: HttpInterceptor,
    private val dataPersistence: DataPersistence
) {
    companion object {
        const val TOP_NAV_HEIGHT = 30
        const val FILTER_BAR_HEIGHT = 28
        const val INSPECTOR_BAR_HEIGHT = 24
        const val MAIN_VERTICAL_SPLIT_WEIGHT = 0.55
    }

    private enum class StatusFilter {
        ALL,
        SQL_ERROR,
        INTERESTING,
        SCANNING,
        SKIPPED
    }

    private val userInterface = api.userInterface()
    private val configs = dataPersistence.config
    private val numberFormat = NumberFormat.getIntegerInstance()

    private var currentMD5: String? = null
    private var inspectingFuzzRow: Boolean = false
    private var currentInspectedRequest: HttpRequest? = null
    private var currentInspectedTitle: String? = null

    private var activeFilter: StatusFilter = StatusFilter.ALL
    private var searchQuery: String = ""

    // Views & synced controls
    private lateinit var rootPanel: JPanel
    private lateinit var cardLayout: CardLayout
    private lateinit var cardContainer: JPanel
    private lateinit var settingPanel: SettingPanel

    private lateinit var btnScanningToggle: BurpStatusToggleButton
    private lateinit var chipScope: BurpChipToggle
    private lateinit var chipProxy: BurpChipToggle
    private lateinit var chipRepeater: BurpChipToggle

    // Filter pills
    private lateinit var pillAll: BurpFilterPill
    private lateinit var pillSqlError: BurpFilterPill
    private lateinit var pillInteresting: BurpFilterPill
    private lateinit var pillScanning: BurpFilterPill
    private lateinit var pillSkipped: BurpFilterPill
    private lateinit var searchField: BurpSearchField

    // Tables & sorters
    private lateinit var logTable: JTable
    private lateinit var logSorter: TableRowSorter<LogEntry>
    private lateinit var modifiedLogTable: ModifiedLogTable

    // Editors & compact Inspector bar
    private lateinit var requestView: HttpRequestEditor
    private lateinit var responseView: HttpResponseEditor
    private lateinit var requestResponseSplit: JSplitPane
    private lateinit var inspectorModeLabel: JLabel
    private lateinit var inspectorSummaryLabel: JLabel
    private lateinit var inspectorStatusLabel: JLabel
    private lateinit var btnSendToRepeater: BurpActionButton
    private lateinit var btnSplitLayout: BurpActionButton

    private var filterCountTimer: Timer? = null

    fun buildUI(): Component {
        BurpTheme.installFromApi(api)

        // 1. Native Burp Request / Response editors
        requestView = userInterface.createHttpRequestEditor(EditorOptions.READ_ONLY)
        responseView = userInterface.createHttpResponseEditor(EditorOptions.READ_ONLY)

        // 2. Settings panel with bi-directional quick-control sync
        settingPanel = SettingPanel(dataPersistence) {
            syncQuickControlsFromConfig()
        }

        // 3. Build Logs workspace (preserving strict 3-pane layout with maximum table/editor space)
        val logsWorkspace = buildLogsWorkspace()

        // 4. Card container switching between Logs & Settings
        cardLayout = CardLayout()
        cardContainer = JPanel(cardLayout).apply {
            isOpaque = true
            background = BurpTheme.panelBg()
            add(logsWorkspace, "logs")
            add(settingPanel, "settings")
        }

        // 5. Ultra-slim Top Navigation Strip + right-aligned live quick controls
        val topNavStrip = buildTopNavigationStrip()

        rootPanel = object : JPanel(BorderLayout()) {
            override fun updateUI() {
                super.updateUI()
                background = BurpTheme.panelBg()
            }
        }.apply {
            isOpaque = true
            background = BurpTheme.panelBg()
            add(topNavStrip, BorderLayout.NORTH)
            add(cardContainer, BorderLayout.CENTER)
        }

        // Apply Burp Suite native theme to the entire component hierarchy
        runCatching { userInterface.applyThemeToComponent(rootPanel) }

        // Ensure compact table defaults & counts are initialized cleanly after theme application
        BurpTheme.styleTableDefaults(logTable)
        BurpTheme.styleTableDefaults(modifiedLogTable)
        updateFilterCounts()

        return rootPanel
    }

    private fun buildTopNavigationStrip(): JPanel {
        val navBar = object : JPanel(BorderLayout(8, 0)) {
            override fun updateUI() {
                super.updateUI()
                background = BurpTheme.headerBarBg()
            }
        }.apply {
            name = "topNavigationStrip"
            isOpaque = true
            background = BurpTheme.headerBarBg()
            border = BorderFactory.createCompoundBorder(
                BurpTheme.dynamicMatteBorder(0, 0, 1, 0),
                EmptyBorder(0, 8, 0, 8)
            )
            preferredSize = Dimension(100, TOP_NAV_HEIGHT)
            minimumSize = Dimension(100, TOP_NAV_HEIGHT)
        }

        // Left: Compact underline tabs ("Logs", "Settings")
        val tabsGroup = ButtonGroup()
        val tabLogs = BurpUnderlineTabButton("Logs", initialSelected = true) {
            cardLayout.show(cardContainer, "logs")
        }
        val tabSettings = BurpUnderlineTabButton("Settings", initialSelected = false) {
            cardLayout.show(cardContainer, "settings")
        }
        tabsGroup.add(tabLogs)
        tabsGroup.add(tabSettings)

        val leftTabs = JPanel(FlowLayout(FlowLayout.LEFT, 2, 1)).apply {
            isOpaque = false
            add(tabLogs)
            add(tabSettings)
        }

        // Right: Compact live quick controls cluster
        btnScanningToggle = BurpStatusToggleButton(
            activeLabel = "Scanning: ON",
            pausedLabel = "Scanning: PAUSED",
            initialActive = configs.startUP
        ) { active ->
            configs.startUP = active
            dataPersistence.updateConfig()
            settingPanel.syncQuickControlsFromConfig()
        }.apply {
            toolTipText = "Toggle passive SQL injection scanning (synced with Settings)"
        }

        chipScope = BurpChipToggle(
            label = "Scope",
            initialSelected = configs.isInScope,
            tooltip = "Restrict scanning to Burp Suite Target Scope"
        ) { selected ->
            configs.isInScope = selected
            dataPersistence.updateConfig()
            settingPanel.syncQuickControlsFromConfig()
        }

        chipProxy = BurpChipToggle(
            label = "Proxy",
            initialSelected = configs.proxy,
            tooltip = "Scan requests passing through Burp Proxy"
        ) { selected ->
            configs.proxy = selected
            dataPersistence.updateConfig()
            settingPanel.syncQuickControlsFromConfig()
        }

        chipRepeater = BurpChipToggle(
            label = "Repeater",
            initialSelected = configs.repeater,
            tooltip = "Scan requests issued from Burp Repeater"
        ) { selected ->
            configs.repeater = selected
            dataPersistence.updateConfig()
            settingPanel.syncQuickControlsFromConfig()
        }

        val divider = object : JComponent() {
            override fun getPreferredSize(): Dimension = Dimension(1, 14)
            override fun paintComponent(g: Graphics) {
                g.color = BurpTheme.borderColor()
                g.fillRect(0, 0, 1, height)
            }
        }

        val rightControls = JPanel(FlowLayout(FlowLayout.RIGHT, 5, 3)).apply {
            isOpaque = false
            add(btnScanningToggle)
            add(Box.createHorizontalStrut(2))
            add(divider)
            add(Box.createHorizontalStrut(2))
            add(chipScope)
            add(chipProxy)
            add(chipRepeater)
        }

        navBar.add(leftTabs, BorderLayout.WEST)
        navBar.add(rightControls, BorderLayout.EAST)
        return navBar
    }

    private fun buildLogsWorkspace(): JPanel {
        val workspace = object : JPanel(BorderLayout()) {
            override fun updateUI() {
                super.updateUI()
                background = BurpTheme.panelBg()
            }
        }.apply {
            isOpaque = true
            background = BurpTheme.panelBg()
        }

        // 1. Ultra-slim Filter & Search Toolbar (28px)
        val filterToolbar = buildFilterToolbar()
        workspace.add(filterToolbar, BorderLayout.NORTH)

        // 2. Top-Right: Fuzz Results Table directly inside scroll pane (no redundant section header)
        modifiedLogTable = ModifiedLogTable(modifiedLog, requestView, responseView) { entry, oneBasedIdx ->
            inspectingFuzzRow = true
            currentInspectedRequest = entry.httpRequestResponse.request()
            currentInspectedTitle = "SQL Scout: ${entry.parameter}"
            btnSendToRepeater.isEnabled = true
            updateInspectorForFuzz(entry, oneBasedIdx)
        }.apply {
            name = "modifiedLogTable"
        }

        val fuzzScrollPane = object : JScrollPane(modifiedLogTable) {
            override fun updateUI() {
                super.updateUI()
                border = BorderFactory.createEmptyBorder()
                viewport?.background = BurpTheme.tableBg()
            }
        }.apply {
            border = BorderFactory.createEmptyBorder()
            viewport.background = BurpTheme.tableBg()
        }

        // 3. Top-Left: Main Requests Table directly inside scroll pane (no redundant section header)
        logTable = createMainLogTable().apply {
            name = "mainLogTable"
        }

        val requestsScrollPane = object : JScrollPane(logTable) {
            override fun updateUI() {
                super.updateUI()
                border = BorderFactory.createEmptyBorder()
                viewport?.background = BurpTheme.tableBg()
            }
        }.apply {
            border = BorderFactory.createEmptyBorder()
            viewport.background = BurpTheme.tableBg()
        }

        // 4. Top Horizontal Split (~65% Left Requests / ~35% Right Fuzz Results)
        val topSplitPane = BurpTheme.createCleanSplitPane(
            orientation = JSplitPane.HORIZONTAL_SPLIT,
            first = requestsScrollPane,
            second = fuzzScrollPane,
            resizeWeight = 0.65
        )

        // 5. Bottom Inspector Pane: Compact Context Bar (24px) + Request/Response Editors
        val bottomInspectorPane = buildInspectorPane()

        // 6. Main Vertical Split (balanced ~55/45 so ~10 log rows + Request/Response fit comfortably)
        val mainVerticalSplit = BurpTheme.createCleanSplitPane(
            orientation = JSplitPane.VERTICAL_SPLIT,
            first = topSplitPane,
            second = bottomInspectorPane,
            resizeWeight = MAIN_VERTICAL_SPLIT_WEIGHT
        )

        workspace.add(mainVerticalSplit, BorderLayout.CENTER)

        // Listen for model updates to refresh filter pill counts
        logs.addTableModelListener(TableModelListener { scheduleCountsRefresh() })

        return workspace
    }

    private fun buildFilterToolbar(): JPanel {
        val bar = object : JPanel(BorderLayout(8, 0)) {
            override fun updateUI() {
                super.updateUI()
                background = BurpTheme.subtleSurfaceBg()
            }
        }.apply {
            name = "filterToolbar"
            isOpaque = true
            background = BurpTheme.subtleSurfaceBg()
            border = BorderFactory.createCompoundBorder(
                BurpTheme.dynamicMatteBorder(0, 0, 1, 0),
                EmptyBorder(2, 8, 2, 8)
            )
            preferredSize = Dimension(100, FILTER_BAR_HEIGHT)
            minimumSize = Dimension(100, FILTER_BAR_HEIGHT)
        }

        // Left: Low-noise compact status filter pills
        val filterGroup = ButtonGroup()
        pillAll = BurpFilterPill("All", null, initialSelected = true) { setStatusFilter(StatusFilter.ALL) }
        pillSqlError = BurpFilterPill("SQL Error", BurpTheme.Severity.CRITICAL) { setStatusFilter(StatusFilter.SQL_ERROR) }
        pillInteresting = BurpFilterPill("Interesting", BurpTheme.Severity.INTERESTING) { setStatusFilter(StatusFilter.INTERESTING) }
        pillScanning = BurpFilterPill("Scanning", BurpTheme.Severity.SCANNING) { setStatusFilter(StatusFilter.SCANNING) }
        pillSkipped = BurpFilterPill("Skipped", BurpTheme.Severity.MUTED) { setStatusFilter(StatusFilter.SKIPPED) }

        listOf(pillAll, pillSqlError, pillInteresting, pillScanning, pillSkipped).forEach {
            filterGroup.add(it)
        }

        val leftPills = JPanel(FlowLayout(FlowLayout.LEFT, 3, 1)).apply {
            isOpaque = false
            add(pillAll)
            add(pillSqlError)
            add(pillInteresting)
            add(pillScanning)
            add(pillSkipped)
        }

        // Right: Compact Instant Search + Clear button
        searchField = BurpSearchField("Search host, path...") { query ->
            searchQuery = query.trim()
            applyTableFilters()
        }

        val btnClear = BurpActionButton(
            label = "Clear",
            style = BurpActionButton.ButtonStyle.OUTLINED,
            tooltip = "Clear all request logs, fuzz results, and scan dedup cache",
            buttonHeight = 22
        ) {
            confirmAndClearHistory()
        }

        val rightTools = JPanel(FlowLayout(FlowLayout.RIGHT, 6, 0)).apply {
            isOpaque = false
            add(searchField)
            add(btnClear)
        }

        bar.add(leftPills, BorderLayout.WEST)
        bar.add(rightTools, BorderLayout.EAST)
        return bar
    }

    private fun buildInspectorPane(): JPanel {
        val inspector = JPanel(BorderLayout()).apply {
            isOpaque = false
        }

        // Ultra-slim Context Header (24px), clean plain typography without bulky pill borders
        val contextBar = object : JPanel(BorderLayout(8, 0)) {
            override fun updateUI() {
                super.updateUI()
                background = BurpTheme.subtleSurfaceBg()
            }
        }.apply {
            name = "inspectorContextBar"
            isOpaque = true
            background = BurpTheme.subtleSurfaceBg()
            border = BorderFactory.createCompoundBorder(
                BurpTheme.dynamicMatteBorder(0, 0, 1, 0),
                EmptyBorder(1, 8, 1, 8)
            )
            preferredSize = Dimension(100, INSPECTOR_BAR_HEIGHT)
            minimumSize = Dimension(100, INSPECTOR_BAR_HEIGHT)
        }

        val inspectingLabel = ThemedLabel("Inspecting:", BurpTheme::textMuted).apply {
            font = BurpTheme.uiFont(-0.5f, Font.BOLD)
        }

        inspectorModeLabel = JLabel("").apply {
            font = BurpTheme.uiFont(-0.5f, Font.BOLD)
            foreground = BurpTheme.accent()
            isVisible = false
        }

        inspectorSummaryLabel = ThemedLabel("No request selected", BurpTheme::textMuted).apply {
            font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
            minimumSize = Dimension(40, 18)
        }

        inspectorStatusLabel = JLabel("").apply {
            font = BurpTheme.monoFont(-0.5f, Font.BOLD)
            foreground = BurpTheme.textSecondary()
            isVisible = false
        }

        val leftContext = JPanel(GridBagLayout()).apply {
            isOpaque = false
            val gbc = GridBagConstraints().apply {
                gridy = 0
                anchor = GridBagConstraints.WEST
                insets = Insets(0, 0, 0, 6)
            }
            gbc.gridx = 0
            gbc.weightx = 0.0
            add(inspectingLabel, gbc)

            gbc.gridx = 1
            add(inspectorModeLabel, gbc)

            gbc.gridx = 2
            gbc.weightx = 1.0
            gbc.fill = GridBagConstraints.HORIZONTAL
            add(inspectorSummaryLabel, gbc)

            gbc.gridx = 3
            gbc.weightx = 0.0
            gbc.fill = GridBagConstraints.NONE
            gbc.insets = Insets(0, 4, 0, 4)
            add(inspectorStatusLabel, gbc)
        }

        btnSendToRepeater = BurpActionButton(
            label = "Send to Repeater",
            style = BurpActionButton.ButtonStyle.OUTLINED,
            tooltip = "Send currently inspected HTTP request to Burp Repeater",
            buttonHeight = 20
        ) {
            currentInspectedRequest?.let { req ->
                val title = currentInspectedTitle ?: "SQL Scout"
                runCatching { api.repeater().sendToRepeater(req, title) }
            }
        }.apply {
            isEnabled = false
        }

        requestResponseSplit = BurpTheme.createCleanSplitPane(
            orientation = JSplitPane.HORIZONTAL_SPLIT,
            first = requestView.uiComponent(),
            second = responseView.uiComponent(),
            resizeWeight = 0.5
        )

        btnSplitLayout = BurpActionButton(
            label = "Side-by-Side",
            style = BurpActionButton.ButtonStyle.OUTLINED,
            tooltip = "Toggle Request / Response layout between Side-by-Side and Top-Bottom",
            leadingIcon = SplitLayoutIcon { requestResponseSplit.orientation == JSplitPane.HORIZONTAL_SPLIT },
            buttonHeight = 20
        ) {
            toggleEditorSplitOrientation()
        }

        val rightActions = JPanel(FlowLayout(FlowLayout.RIGHT, 5, 1)).apply {
            isOpaque = false
            add(btnSendToRepeater)
            add(btnSplitLayout)
        }

        contextBar.add(leftContext, BorderLayout.CENTER)
        contextBar.add(rightActions, BorderLayout.EAST)

        inspector.add(contextBar, BorderLayout.NORTH)
        inspector.add(requestResponseSplit, BorderLayout.CENTER)
        return inspector
    }

    private fun toggleEditorSplitOrientation() {
        val nextHorizontal = requestResponseSplit.orientation != JSplitPane.HORIZONTAL_SPLIT
        requestResponseSplit.orientation =
            if (nextHorizontal) JSplitPane.HORIZONTAL_SPLIT else JSplitPane.VERTICAL_SPLIT
        requestResponseSplit.resizeWeight = 0.5
        requestResponseSplit.setDividerLocation(0.5)
        btnSplitLayout.text = if (nextHorizontal) "Side-by-Side" else "Top-Bottom"
        btnSplitLayout.revalidate()
        btnSplitLayout.repaint()
    }

    private fun createMainLogTable(): JTable {
        val table = object : JTable(logs) {
            override fun updateUI() {
                super.updateUI()
                BurpTheme.styleTableDefaults(this)
            }

            override fun changeSelection(rowIndex: Int, columnIndex: Int, toggle: Boolean, extend: Boolean) {
                super.changeSelection(rowIndex, columnIndex, toggle, extend)
                if (rowIndex !in 0 until rowCount) return
                selectMainRow(rowIndex)
            }
        }

        BurpTheme.styleTableDefaults(table)
        table.autoResizeMode = JTable.AUTO_RESIZE_ALL_COLUMNS
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION)

        // Explicit TableRowSorter with semantic Flag ordering + Filter support
        logSorter = TableRowSorter(logs).apply {
            setComparator(7) { a, b ->
                flagSortRank(a?.toString().orEmpty()).compareTo(flagSortRank(b?.toString().orEmpty()))
            }
        }
        table.rowSorter = logSorter

        // Tight min/pref/max on short columns so Path absorbs almost all remaining horizontal space
        table.columnModel.apply {
            getColumn(0).apply { minWidth = 28; preferredWidth = 34; maxWidth = 46 }                 // #
            getColumn(1).apply { minWidth = 42; preferredWidth = 50; maxWidth = 62 }                 // Method
            getColumn(2).apply { minWidth = 85; preferredWidth = 125; maxWidth = 185 }               // Host
            getColumn(3).apply { minWidth = 200; preferredWidth = 480; maxWidth = Int.MAX_VALUE }    // Path
            getColumn(4).apply { minWidth = 40; preferredWidth = 46; maxWidth = 58 }                 // Status
            getColumn(5).apply { minWidth = 48; preferredWidth = 58; maxWidth = 76 }                 // Length
            getColumn(6).apply { minWidth = 44; preferredWidth = 54; maxWidth = 72 }                 // MIME
            getColumn(7).apply { minWidth = 64; preferredWidth = 78; maxWidth = 98 }                 // Flag
        }

        setupMainTableRenderers(table)

        // Clicking an already-selected main row after inspecting a fuzz row restores baseline view
        val popupMenu = createPopupMenu(table)
        table.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    val row = table.rowAtPoint(e.point)
                    if (row >= 0) {
                        table.setRowSelectionInterval(row, row)
                        popupMenu.show(e.component, e.x, e.y)
                    }
                } else if (SwingUtilities.isLeftMouseButton(e) && inspectingFuzzRow) {
                    val row = table.rowAtPoint(e.point)
                    if (row >= 0 && row == table.selectedRow) {
                        selectMainRow(row, forceReloadBaseline = true)
                    }
                }
            }
        })

        return table
    }

    private fun setupMainTableRenderers(table: JTable) {
        fun rowSeverity(modelRow: Int): BurpTheme.Severity {
            val entry = logs.getEntryByIndex(modelRow) ?: return BurpTheme.Severity.NONE
            return severityForLogEntry(entry)
        }

        fun rowTint(modelRow: Int): Color {
            val sev = rowSeverity(modelRow)
            return when (sev) {
                BurpTheme.Severity.CRITICAL,
                BurpTheme.Severity.INTERESTING -> BurpTheme.severityColors(sev).rowTint

                else -> table.background
            }
        }

        // Clean plain-text renderer for all columns (no pill/badge boxes on Method or Flag)
        val cellRenderer = object : DefaultTableCellRenderer() {
            private var accentBarColor: Color? = null

            override fun getTableCellRendererComponent(
                tbl: JTable,
                value: Any?,
                isSelected: Boolean,
                hasFocus: Boolean,
                row: Int,
                column: Int
            ): Component {
                super.getTableCellRendererComponent(tbl, value, isSelected, false, row, column)
                val modelRow = tbl.convertRowIndexToModel(row)
                val sev = rowSeverity(modelRow)

                accentBarColor = if (
                    column == 0 && (sev == BurpTheme.Severity.CRITICAL || sev == BurpTheme.Severity.INTERESTING)
                ) {
                    BurpTheme.severityColors(sev).accentBar
                } else {
                    null
                }

                background = if (isSelected) tbl.selectionBackground else rowTint(modelRow)

                when (column) {
                    0 -> { // #
                        horizontalAlignment = SwingConstants.RIGHT
                        font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                        foreground = if (isSelected) tbl.selectionForeground else BurpTheme.textMuted()
                        text = value?.toString().orEmpty()
                        toolTipText = null
                        border = EmptyBorder(0, 6, 0, 5)
                    }

                    1 -> { // Method - clean plain text (no pill background)
                        horizontalAlignment = SwingConstants.LEFT
                        font = BurpTheme.uiFont(0f, Font.PLAIN)
                        foreground = if (isSelected) tbl.selectionForeground else tbl.foreground
                        val s = value?.toString().orEmpty().uppercase()
                        text = s
                        toolTipText = null
                        border = EmptyBorder(0, 6, 0, 4)
                    }

                    2 -> { // Host
                        horizontalAlignment = SwingConstants.LEFT
                        font = BurpTheme.uiFont(0f, Font.PLAIN)
                        foreground = if (isSelected) tbl.selectionForeground else tbl.foreground
                        val s = value?.toString().orEmpty()
                        text = s
                        toolTipText = s.ifBlank { null }
                        border = EmptyBorder(0, 6, 0, 6)
                    }

                    3 -> { // Path
                        horizontalAlignment = SwingConstants.LEFT
                        font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                        foreground = if (isSelected) tbl.selectionForeground else tbl.foreground
                        val s = value?.toString().orEmpty()
                        text = s
                        toolTipText = s.ifBlank { null }
                        border = EmptyBorder(0, 6, 0, 6)
                    }

                    4 -> { // Status
                        horizontalAlignment = SwingConstants.RIGHT
                        font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                        val code = value?.toString()?.toIntOrNull()
                        foreground = when {
                            isSelected -> tbl.selectionForeground
                            code != null -> BurpTheme.statusTextColor(code)
                            else -> tbl.foreground
                        }
                        text = value?.toString().orEmpty()
                        toolTipText = null
                        border = EmptyBorder(0, 4, 0, 6)
                    }

                    5 -> { // Length
                        horizontalAlignment = SwingConstants.RIGHT
                        font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                        foreground = if (isSelected) tbl.selectionForeground else BurpTheme.textSecondary()
                        val num = (value as? Number)?.toLong() ?: value?.toString()?.toLongOrNull()
                        text = if (num != null) numberFormat.format(num) else value?.toString().orEmpty()
                        toolTipText = null
                        border = EmptyBorder(0, 4, 0, 6)
                    }

                    6 -> { // MIME
                        horizontalAlignment = SwingConstants.LEFT
                        font = BurpTheme.uiFont(-0.5f, Font.PLAIN)
                        foreground = if (isSelected) tbl.selectionForeground else BurpTheme.textMuted()
                        val s = value?.toString().orEmpty()
                        text = s
                        toolTipText = s.ifBlank { null }
                        border = EmptyBorder(0, 6, 0, 4)
                    }

                    7 -> { // Flag - clean plain text with restrained semantic text color (zero pill boxes)
                        horizontalAlignment = SwingConstants.LEFT
                        val flag = value?.toString().orEmpty()
                        text = flag
                        toolTipText = flag.ifBlank { null }
                        font = BurpTheme.uiFont(
                            0f,
                            if (flag == LogEntry.FLAG_SQL_ERROR) Font.BOLD else Font.PLAIN
                        )
                        foreground = if (isSelected) {
                            tbl.selectionForeground
                        } else {
                            when (flag) {
                                LogEntry.FLAG_SQL_ERROR -> BurpTheme.severityColors(BurpTheme.Severity.CRITICAL).pillFg
                                LogEntry.FLAG_INTERESTING -> BurpTheme.severityColors(BurpTheme.Severity.INTERESTING).pillFg
                                LogEntry.FLAG_SCANNING -> BurpTheme.severityColors(BurpTheme.Severity.SCANNING).pillFg
                                else -> BurpTheme.textMuted()
                            }
                        }
                        border = EmptyBorder(0, 6, 0, 6)
                    }

                    else -> {
                        horizontalAlignment = SwingConstants.LEFT
                        font = BurpTheme.uiFont(0f, Font.PLAIN)
                        foreground = if (isSelected) tbl.selectionForeground else tbl.foreground
                        border = EmptyBorder(0, 6, 0, 6)
                    }
                }
                return this
            }

            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                accentBarColor?.let { bar ->
                    g.color = bar
                    g.fillRect(0, 0, 3, height)
                }
            }
        }

        for (col in 0 until table.columnCount) {
            table.columnModel.getColumn(col).cellRenderer = cellRenderer
        }
    }

    private fun selectMainRow(viewRowIndex: Int, forceReloadBaseline: Boolean = false) {
        if (viewRowIndex !in 0 until logTable.rowCount) return
        val modelRow = logTable.convertRowIndexToModel(viewRowIndex)
        val md5 = logs.getEntryMD5ByIndex(modelRow) ?: return
        val entry = logs.getEntry(md5) ?: return

        val md5Changed = currentMD5 != md5
        if (md5Changed || forceReloadBaseline) {
            currentMD5 = md5
            inspectingFuzzRow = false

            if (md5Changed) {
                modifiedLog.setCurrentEntry(md5)
                SwingUtilities.invokeLater {
                    modifiedLog.sortByColor()
                    modifiedLogTable.resetSortToDefault()
                    modifiedLogTable.clearSelection()
                    modifiedLogTable.repaint()
                }
            } else {
                modifiedLogTable.clearSelection()
            }

            val reqResp = entry.requestResponse
            requestView.request = reqResp.request()
            responseView.response = reqResp.response()
            runCatching { responseView.setSearchExpression("") }

            currentInspectedRequest = reqResp.request()
            currentInspectedTitle = "SQL Scout: ${entry.path.substringBefore('?').take(28)}"
            btnSendToRepeater.isEnabled = true
            updateInspectorForBaseline(entry)
        }
    }

    // --- Compact Context Bar Helpers ---

    private fun updateInspectorForBaseline(entry: LogEntryModel) {
        inspectorModeLabel.text = "Baseline ·"
        inspectorModeLabel.foreground = BurpTheme.textSecondary()
        inspectorModeLabel.isVisible = true

        val summary = "${entry.method} ${truncateText(entry.path, 86)}"
        inspectorSummaryLabel.text = summary
        inspectorSummaryLabel.toolTipText = "${entry.method} ${entry.host}${entry.path}"
        inspectorSummaryLabel.foreground = BurpTheme.textPrimary()

        val statusCode = entry.status.toInt()
        inspectorStatusLabel.text = "HTTP $statusCode"
        inspectorStatusLabel.foreground = BurpTheme.statusTextColor(statusCode)
        inspectorStatusLabel.isVisible = true
    }

    private fun updateInspectorForFuzz(entry: ModifiedLogDataModel, oneBasedIdx: Int) {
        inspectorModeLabel.text = "Fuzz #$oneBasedIdx ·"
        inspectorModeLabel.foreground = BurpTheme.accent()
        inspectorModeLabel.isVisible = true

        val payloadDisplay = truncateText(entry.payload, 48)
        val summary = "param: ${entry.parameter} · payload: $payloadDisplay"
        inspectorSummaryLabel.text = summary
        inspectorSummaryLabel.toolTipText = "Parameter: ${entry.parameter} | Payload: ${entry.payload} | Diff: ${entry.diff}"
        inspectorSummaryLabel.foreground = BurpTheme.textPrimary()

        val sev = BurpTheme.classifyModifiedSeverity(entry.color.getOrNull(0), entry.vulnerability, entry.diff)
        val badgeText = "${entry.diff.replace("+ ", "+").replace("- ", "-")} · HTTP ${entry.status}"
        inspectorStatusLabel.text = badgeText
        inspectorStatusLabel.foreground = when (sev) {
            BurpTheme.Severity.CRITICAL,
            BurpTheme.Severity.WARNING,
            BurpTheme.Severity.INTERESTING -> BurpTheme.severityColors(sev).pillFg

            else -> BurpTheme.textSecondary()
        }
        inspectorStatusLabel.isVisible = true
    }

    private fun setInspectorEmpty() {
        inspectorModeLabel.text = ""
        inspectorModeLabel.isVisible = false
        inspectorSummaryLabel.text = "No request selected"
        inspectorSummaryLabel.toolTipText = null
        inspectorSummaryLabel.foreground = BurpTheme.textMuted()
        inspectorStatusLabel.text = ""
        inspectorStatusLabel.isVisible = false
    }

    private fun resetInspectionState() {
        currentMD5 = null
        inspectingFuzzRow = false
        currentInspectedRequest = null
        currentInspectedTitle = null
        btnSendToRepeater.isEnabled = false

        runCatching { requestView.request = null }
            .onFailure { runCatching { requestView.request = HttpRequest.httpRequest() } }
        runCatching { responseView.response = null }
            .onFailure { runCatching { responseView.response = HttpResponse.httpResponse() } }
        runCatching { responseView.setSearchExpression("") }

        setInspectorEmpty()
    }

    // --- Filtering & Counts ---

    private fun setStatusFilter(filter: StatusFilter) {
        activeFilter = filter
        applyTableFilters()
    }

    private fun applyTableFilters() {
        val query = searchQuery.lowercase()
        val filter = activeFilter

        if (filter == StatusFilter.ALL && query.isEmpty()) {
            logSorter.rowFilter = null
        } else {
            logSorter.rowFilter = object : RowFilter<LogEntry, Int>() {
                override fun include(entry: Entry<out LogEntry, out Int>): Boolean {
                    val flag = entry.getStringValue(7)
                    val statusMatches = when (filter) {
                        StatusFilter.ALL -> true
                        StatusFilter.SQL_ERROR -> flag == LogEntry.FLAG_SQL_ERROR
                        StatusFilter.INTERESTING -> flag == LogEntry.FLAG_INTERESTING
                        StatusFilter.SCANNING -> flag == LogEntry.FLAG_SCANNING
                        StatusFilter.SKIPPED -> flag == LogEntry.FLAG_MAX_PARAMS || flag == LogEntry.FLAG_SKIP_URL
                    }
                    if (!statusMatches) return false

                    if (query.isEmpty()) return true
                    val method = entry.getStringValue(1).lowercase()
                    val host = entry.getStringValue(2).lowercase()
                    val path = entry.getStringValue(3).lowercase()
                    return host.contains(query) ||
                        path.contains(query) ||
                        method.contains(query) ||
                        flag.lowercase().contains(query)
                }
            }
        }
    }

    private fun scheduleCountsRefresh() {
        SwingUtilities.invokeLater {
            filterCountTimer?.stop()
            filterCountTimer = Timer(80) {
                updateFilterCounts()
            }.apply {
                isRepeats = false
                start()
            }
        }
    }

    private fun updateFilterCounts() {
        val snapshot = logs.getAllEntriesSnapshot()
        var sqlErrorCount = 0
        var interestingCount = 0
        var scanningCount = 0
        var skippedCount = 0

        for (entry in snapshot) {
            when (logs.getFlagDisplay(entry)) {
                LogEntry.FLAG_SQL_ERROR -> sqlErrorCount++
                LogEntry.FLAG_INTERESTING -> interestingCount++
                LogEntry.FLAG_SCANNING -> scanningCount++
                LogEntry.FLAG_MAX_PARAMS, LogEntry.FLAG_SKIP_URL -> skippedCount++
            }
        }

        pillAll.setCount(snapshot.size)
        pillSqlError.setCount(sqlErrorCount)
        pillInteresting.setCount(interestingCount)
        pillScanning.setCount(scanningCount)
        pillSkipped.setCount(skippedCount)
    }

    // --- Quick Controls Bi-Directional Sync ---

    private fun syncQuickControlsFromConfig() {
        SwingUtilities.invokeLater {
            btnScanningToggle.setSilentSelected(configs.startUP)
            chipScope.setSilentSelected(configs.isInScope)
            chipProxy.setSilentSelected(configs.proxy)
            chipRepeater.setSilentSelected(configs.repeater)
        }
    }

    // --- Context Menu & Clear Actions ---

    private fun createPopupMenu(table: JTable): JPopupMenu {
        val popupMenu = JPopupMenu()

        val sendToRepeaterItem = JMenuItem("Send to Repeater")
        sendToRepeaterItem.addActionListener {
            val row = table.selectedRow
            if (row >= 0) {
                val modelRow = table.convertRowIndexToModel(row)
                val entry = logs.getEntryByIndex(modelRow)
                entry?.let {
                    runCatching {
                        api.repeater().sendToRepeater(
                            it.requestResponse.request(),
                            "SQL Scout: ${it.path.substringBefore('?').take(28)}"
                        )
                    }
                }
            }
        }

        val deleteSelectedItem = JMenuItem("Delete Selected Item")
        deleteSelectedItem.addActionListener {
            val row = table.selectedRow
            if (row >= 0) {
                val modelRow = table.convertRowIndexToModel(row)
                val deletedMd5 = logs.getEntryMD5ByIndex(modelRow)
                synchronized(logs) {
                    logs.deleteSelectedItem(modelRow)
                }
                if (deletedMd5 != null) {
                    modifiedLog.removeEntry(deletedMd5)
                    if (currentMD5 == deletedMd5) {
                        resetInspectionState()
                    }
                }
                updateFilterCounts()
            }
        }

        val clearLogsMenuItem = JMenuItem("Clear History")
        clearLogsMenuItem.addActionListener {
            clearAllHistory()
        }

        popupMenu.add(sendToRepeaterItem)
        popupMenu.addSeparator()
        popupMenu.add(deleteSelectedItem)
        popupMenu.addSeparator()
        popupMenu.add(clearLogsMenuItem)

        return popupMenu
    }

    private fun confirmAndClearHistory() {
        if (logs.rowCount == 0) {
            clearAllHistory()
            return
        }
        val hasFindings = logs.getAllEntriesSnapshot().any { it.hasVulnerability || it.interesting }
        if (hasFindings) {
            val confirm = JOptionPane.showConfirmDialog(
                rootPanel,
                "Clear all ${logs.rowCount} logged requests and fuzz results (including detected findings)?",
                "Clear SQL Scout History",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
            )
            if (confirm != JOptionPane.YES_OPTION) return
        }
        clearAllHistory()
    }

    private fun clearAllHistory() {
        synchronized(logs) {
            logs.clear()
            modifiedLog.clear()
            GenerateRequests.cleanData()
        }
        logTable.clearSelection()
        modifiedLogTable.clearSelection()
        resetInspectionState()
        updateFilterCounts()
    }

    // --- Semantic Mapping Helpers ---

    private fun severityForLogEntry(entry: LogEntryModel): BurpTheme.Severity =
        severityForFlag(logs.getFlagDisplay(entry))

    private fun severityForFlag(flag: String): BurpTheme.Severity = when (flag) {
        LogEntry.FLAG_SQL_ERROR -> BurpTheme.Severity.CRITICAL
        LogEntry.FLAG_INTERESTING -> BurpTheme.Severity.INTERESTING
        LogEntry.FLAG_SCANNING -> BurpTheme.Severity.SCANNING
        LogEntry.FLAG_MAX_PARAMS, LogEntry.FLAG_SKIP_URL -> BurpTheme.Severity.WARNING
        else -> BurpTheme.Severity.MUTED
    }

    private fun flagSortRank(flag: String): Int = when (flag) {
        LogEntry.FLAG_SQL_ERROR -> 0
        LogEntry.FLAG_INTERESTING -> 1
        LogEntry.FLAG_SCANNING -> 2
        LogEntry.FLAG_MAX_PARAMS -> 3
        LogEntry.FLAG_SKIP_URL -> 4
        else -> 5
    }

    private fun truncateText(text: String, maxLen: Int): String =
        if (text.length <= maxLen) text else text.take(maxLen - 1) + "…"
}
