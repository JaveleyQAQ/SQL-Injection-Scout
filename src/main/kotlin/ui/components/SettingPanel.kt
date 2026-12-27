package ui.components

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import config.Configs
import config.DataPersistence
import ui.theme.BurpActionButton
import ui.theme.BurpCardPanel
import ui.theme.BurpInlinePill
import ui.theme.BurpTheme
import ui.theme.ThemedLabel
import ui.theme.ThemedTextArea
import ui.theme.ThemedTextField
import java.awt.*
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.*
import java.nio.charset.StandardCharsets
import javax.imageio.ImageIO
import javax.swing.*
import javax.swing.border.EmptyBorder
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.filechooser.FileNameExtensionFilter

class SettingPanel(
    private val dataPersistence: DataPersistence,
    private val onQuickConfigChanged: () -> Unit = {}
) : JPanel(BorderLayout()) {

    private val configs = dataPersistence.config
    private val gson: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    @Volatile
    private var isUpdatingUI = false

    private val debounceListeners = mutableListOf<DebouncedDocumentListener>()

    // Synced engine/scope toggles
    private val cbStartUp = createToggleCheckBox(configs.startUP) {
        configs.startUP = it
        save()
        onQuickConfigChanged()
    }
    private val cbOnlyScope = createToggleCheckBox(configs.isInScope) {
        configs.isInScope = it
        save()
        onQuickConfigChanged()
    }
    private val cbProxy = createToggleCheckBox(configs.proxy) {
        configs.proxy = it
        save()
        onQuickConfigChanged()
    }
    private val cbRepeater = createToggleCheckBox(configs.repeater) {
        configs.repeater = it
        save()
        onQuickConfigChanged()
    }
    private val cbNullCheck = createToggleCheckBox(configs.nullCheck) {
        configs.nullCheck = it
        save()
    }

    // Numeric thresholds
    private val txtMaxParam = createStyledTextField(configs.maxAllowedParameterCount.toString()) {
        it.toIntOrNull()?.let { v -> configs.maxAllowedParameterCount = v; save() }
    }
    private val txtScanTimeout = createStyledTextField(configs.scanTimeout.toString()) {
        it.toLongOrNull()?.let { v -> configs.scanTimeout = v; save() }
    }
    private val txtFixedInterval = createStyledTextField(configs.fixedIntervalTime.toString()) {
        it.toLongOrNull()?.let { v -> configs.fixedIntervalTime = v; save() }
    }
    private val txtRandomDelay = createStyledTextField(configs.randomCheckTimer.toString()) {
        it.toLongOrNull()?.let { v -> configs.randomCheckTimer = v; save() }
    }

    // Filter & parsing inputs
    private val txtNeverScanRegex = createStyledTextField(configs.neverScanRegex) {
        configs.neverScanRegex = it
        save()
    }
    private val txtNestedJsonKey = createStyledTextField(configs.nestedJsonParams) {
        configs.nestedJsonParams = it
        save()
    }

    private data class WordlistBinding(
        val textArea: JTextArea,
        val countPill: BurpInlinePill
    )

    private val wordlistBindings = mutableMapOf<String, WordlistBinding>()

    private var headerBar: JPanel? = null
    private var contentGrid: JPanel? = null
    private var scrollPane: JScrollPane? = null

    init {
        isOpaque = true
        background = BurpTheme.panelBg()

        val header = buildHeaderStrip()
        headerBar = header
        add(header, BorderLayout.NORTH)

        val grid = buildContentArea()
        contentGrid = grid

        val scroll = JScrollPane(grid).apply {
            border = BorderFactory.createEmptyBorder()
            viewport.background = BurpTheme.panelBg()
            background = BurpTheme.panelBg()
            verticalScrollBar.unitIncrement = 16
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED
            verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
        }
        scrollPane = scroll
        add(scroll, BorderLayout.CENTER)
    }

    override fun updateUI() {
        super.updateUI()
        background = BurpTheme.panelBg()
        headerBar?.background = BurpTheme.headerBarBg()
        contentGrid?.background = BurpTheme.panelBg()
        scrollPane?.background = BurpTheme.panelBg()
        scrollPane?.viewport?.background = BurpTheme.panelBg()
    }

    /**
     * Synchronizes quick-control checkboxes when changed from LogViewPanel's top bar.
     */
    fun syncQuickControlsFromConfig() {
        SwingUtilities.invokeLater {
            isUpdatingUI = true
            try {
                cbStartUp.isSelected = configs.startUP
                cbOnlyScope.isSelected = configs.isInScope
                cbProxy.isSelected = configs.proxy
                cbRepeater.isSelected = configs.repeater
            } finally {
                isUpdatingUI = false
            }
        }
    }

    private fun save() {
        if (!isUpdatingUI) {
            dataPersistence.updateConfig()
        }
    }

    private fun buildHeaderStrip(): JPanel {
        val header = JPanel(BorderLayout(12, 0)).apply {
            isOpaque = true
            background = BurpTheme.headerBarBg()
            border = BorderFactory.createCompoundBorder(
                BurpTheme.dynamicMatteBorder(0, 0, 1, 0),
                EmptyBorder(12, 18, 12, 18)
            )
        }

        // Left: icon + title + version pill + subtitle
        val left = JPanel(FlowLayout(FlowLayout.LEFT, 12, 0)).apply {
            isOpaque = false
        }

        loadRoundedIcon(34)?.let { icon ->
            left.add(JLabel(icon))
        }

        val titleBlock = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }

        val titleRow = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
        }
        val titleLabel = ThemedLabel("SQL Injection Scout", BurpTheme::textPrimary).apply {
            font = BurpTheme.uiFont(3f, Font.BOLD)
        }
        val versionPill = BurpInlinePill("v${configs.version}", useAccent = true)
        titleRow.add(titleLabel)
        titleRow.add(versionPill)

        val subtitleLabel = ThemedLabel(
            "Passive & semi-active SQL injection scanner · by JaveleyQAQ",
            BurpTheme::textMuted
        ).apply {
            font = BurpTheme.uiFont(-1f, Font.PLAIN)
            border = EmptyBorder(2, 8, 0, 0)
            alignmentX = Component.LEFT_ALIGNMENT
        }

        titleBlock.add(titleRow)
        titleBlock.add(subtitleLabel)
        left.add(titleBlock)

        // Right: Import / Export / Reset Defaults
        val actions = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply {
            isOpaque = false
        }

        val btnImport = BurpActionButton(
            label = "Import",
            style = BurpActionButton.ButtonStyle.OUTLINED,
            tooltip = "Import configuration from JSON file",
            buttonHeight = 25
        ) { performImport() }

        val btnExport = BurpActionButton(
            label = "Export",
            style = BurpActionButton.ButtonStyle.OUTLINED,
            tooltip = "Export current configuration to JSON file",
            buttonHeight = 25
        ) { performExport() }

        val btnReset = BurpActionButton(
            label = "Reset Defaults",
            style = BurpActionButton.ButtonStyle.DANGER_OUTLINED,
            tooltip = "Reset all settings and wordlists to factory defaults",
            buttonHeight = 25
        ) { performInit() }

        actions.add(btnImport)
        actions.add(btnExport)
        actions.add(btnReset)

        header.add(left, BorderLayout.WEST)
        header.add(actions, BorderLayout.EAST)
        return header
    }

    private fun buildContentArea(): JPanel {
        val wrapper = JPanel(GridBagLayout()).apply {
            isOpaque = true
            background = BurpTheme.panelBg()
            border = EmptyBorder(16, 18, 18, 18)
        }

        // Left column: 3 stacked cards
        val leftCol = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        leftCol.add(buildScanEngineCard())
        leftCol.add(Box.createVerticalStrut(14))
        leftCol.add(buildRateLimitingCard())
        leftCol.add(Box.createVerticalStrut(14))
        leftCol.add(buildFilterRulesCard())
        leftCol.add(Box.createVerticalGlue())

        val leftGbc = GridBagConstraints().apply {
            gridx = 0
            gridy = 0
            weightx = 0.48
            weighty = 1.0
            fill = GridBagConstraints.BOTH
            anchor = GridBagConstraints.NORTHWEST
            insets = Insets(0, 0, 0, 8)
        }
        wrapper.add(leftCol, leftGbc)

        // Right column: unified Payloads & Wordlists card
        val rightCard = buildWordlistsCard()
        val rightGbc = GridBagConstraints().apply {
            gridx = 1
            gridy = 0
            weightx = 0.52
            weighty = 1.0
            fill = GridBagConstraints.BOTH
            anchor = GridBagConstraints.NORTHWEST
            insets = Insets(0, 8, 0, 0)
        }
        wrapper.add(rightCard, rightGbc)

        return wrapper
    }

    private fun buildScanEngineCard(): BurpCardPanel {
        val card = BurpCardPanel(
            title = "Scan Engine & Traffic Scope",
            subtitle = "Live-synced with the quick controls in the top bar"
        ).apply {
            alignmentX = Component.LEFT_ALIGNMENT
        }

        card.bodyPanel.layout = BoxLayout(card.bodyPanel, BoxLayout.Y_AXIS)
        card.bodyPanel.add(
            createToggleRow(
                cbStartUp,
                "Enable Passive Scanning",
                "Automatically intercept and fuzz matching HTTP requests"
            )
        )
        card.bodyPanel.add(Box.createVerticalStrut(8))
        card.bodyPanel.add(
            createToggleRow(
                cbOnlyScope,
                "Restrict to Burp Target Scope",
                "Ignore requests outside the active Burp Suite target scope"
            )
        )
        card.bodyPanel.add(Box.createVerticalStrut(8))
        card.bodyPanel.add(
            createToggleRow(
                cbProxy,
                "Proxy Traffic",
                "Scan requests captured through Burp Proxy"
            )
        )
        card.bodyPanel.add(Box.createVerticalStrut(8))
        card.bodyPanel.add(
            createToggleRow(
                cbRepeater,
                "Repeater Traffic",
                "Scan requests issued from Burp Repeater"
            )
        )
        card.bodyPanel.add(Box.createVerticalStrut(8))
        card.bodyPanel.add(
            createToggleRow(
                cbNullCheck,
                "Null Value Check",
                "Test setting individual/all parameters to null and empty JSON payloads"
            )
        )

        return card
    }

    private fun buildRateLimitingCard(): BurpCardPanel {
        val card = BurpCardPanel(
            title = "Rate Limiting & Thresholds",
            subtitle = "Control per-request parameter caps, pacing, and scan timeouts"
        ).apply {
            alignmentX = Component.LEFT_ALIGNMENT
        }

        card.bodyPanel.layout = GridLayout(2, 2, 14, 12)
        card.bodyPanel.add(
            createMetricFieldCell(
                label = "Max Param Count",
                unit = "params",
                field = txtMaxParam,
                hint = "Skip requests exceeding this limit"
            )
        )
        card.bodyPanel.add(
            createMetricFieldCell(
                label = "Scan Timeout",
                unit = "ms",
                field = txtScanTimeout,
                hint = "Max wait before finalizing scan"
            )
        )
        card.bodyPanel.add(
            createMetricFieldCell(
                label = "Fixed Interval",
                unit = "ms",
                field = txtFixedInterval,
                hint = "Base delay between request batches"
            )
        )
        card.bodyPanel.add(
            createMetricFieldCell(
                label = "Random Delay",
                unit = "ms",
                field = txtRandomDelay,
                hint = "Additional random jitter ceiling"
            )
        )

        return card
    }

    private fun buildFilterRulesCard(): BurpCardPanel {
        val card = BurpCardPanel(
            title = "Filter & Parsing Rules",
            subtitle = "Exclude destructive endpoints and unpack escaped JSON fields"
        ).apply {
            alignmentX = Component.LEFT_ALIGNMENT
        }

        card.bodyPanel.layout = BoxLayout(card.bodyPanel, BoxLayout.Y_AXIS)
        card.bodyPanel.add(
            createRuleFieldRow(
                label = "Never Scan URI Regex",
                field = txtNeverScanRegex,
                helper = "Paths matching this regex are marked Skip URL (e.g. (delete|logout|del))"
            )
        )
        card.bodyPanel.add(Box.createVerticalStrut(12))
        card.bodyPanel.add(
            createRuleFieldRow(
                label = "Nested JSON Key",
                field = txtNestedJsonKey,
                helper = "Parameter name whose value contains an embedded JSON string (e.g. biz_content)"
            )
        )

        return card
    }

    private fun buildWordlistsCard(): BurpCardPanel {
        val card = BurpCardPanel(
            title = "Payloads & Wordlists",
            subtitle = "One entry per line · edits auto-save after 300ms"
        )

        val tabbedPane = JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT).apply {
            font = BurpTheme.uiFont(-0.5f, Font.PLAIN)
        }

        fun addWordlistTab(title: String, description: String, list: MutableList<String>) {
            val countPill = BurpInlinePill(formatLineCount(list.size), BurpTheme.Severity.MUTED)

            val metaBar = JPanel(BorderLayout(8, 0)).apply {
                isOpaque = false
                border = EmptyBorder(8, 2, 8, 2)
                add(ThemedLabel(description, BurpTheme::textSecondary).apply {
                    font = BurpTheme.uiFont(-1f, Font.PLAIN)
                }, BorderLayout.CENTER)
                add(countPill, BorderLayout.EAST)
            }

            val textArea = ThemedTextArea(list.joinToString("\n")).apply {
                font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                lineWrap = true
                wrapStyleWord = false
                border = EmptyBorder(8, 10, 8, 10)
            }

            val listener = DebouncedDocumentListener(
                isPaused = { isUpdatingUI },
                onImmediate = {
                    val count = textArea.text.lines().count { it.isNotBlank() }
                    countPill.update(formatLineCount(count), BurpTheme.Severity.MUTED)
                },
                onDebounced = {
                    val lines = textArea.text.lines().filter { it.isNotBlank() }
                    list.clear()
                    list.addAll(lines)
                    save()
                }
            )
            debounceListeners.add(listener)
            textArea.document.addDocumentListener(listener)

            val editorScroll = JScrollPane(textArea).apply {
                border = BurpTheme.dynamicRoundedBorder(radius = 6, padTop = 1, padLeft = 1, padBottom = 1, padRight = 1)
                preferredSize = Dimension(360, 420)
                verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
                verticalScrollBar.unitIncrement = 16
            }

            val tabBody = JPanel(BorderLayout()).apply {
                isOpaque = false
                border = EmptyBorder(4, 2, 2, 2)
                add(metaBar, BorderLayout.NORTH)
                add(editorScroll, BorderLayout.CENTER)
            }

            wordlistBindings[title] = WordlistBinding(textArea, countPill)
            tabbedPane.addTab(title, tabBody)
        }

        addWordlistTab(
            "SQL Payloads",
            "Payloads appended to target parameters to trigger errors or behavioral diffs",
            configs.payloads
        )
        addWordlistTab(
            "Hidden Params",
            "Candidate parameter names injected to uncover hidden SQL inputs (e.g. sort, order)",
            configs.hiddenParams
        )
        addWordlistTab(
            "Boring Words",
            "Regex patterns in responses treated as noise (e.g. generic HTTP 400 validation errors)",
            configs.boringWords
        )
        addWordlistTab(
            "Ignore Params",
            "Parameter names excluded from scanning (e.g. timestamps, nonces, signatures)",
            configs.ignoreParams
        )
        addWordlistTab(
            "MIME Types",
            "Burp response MIME types eligible for passive scanning",
            configs.allowedMimeTypeMimeType
        )
        addWordlistTab(
            "Skip Exts",
            "Static file extensions automatically excluded from scanning",
            configs.uninterestingType
        )

        card.bodyPanel.layout = BorderLayout()
        card.bodyPanel.add(tabbedPane, BorderLayout.CENTER)
        return card
    }

    // --- Row & Field Builders ---

    private fun createToggleRow(checkBox: JCheckBox, title: String, description: String): JPanel {
        val row = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
        }

        checkBox.apply {
            isOpaque = false
            isFocusPainted = false
            verticalAlignment = SwingConstants.TOP
            border = EmptyBorder(2, 0, 0, 0)
        }

        val textCol = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        val titleLbl = ThemedLabel(title, BurpTheme::textPrimary).apply {
            font = BurpTheme.uiFont(0f, Font.BOLD)
            alignmentX = Component.LEFT_ALIGNMENT
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        }
        val descLbl = ThemedLabel(description, BurpTheme::textMuted).apply {
            font = BurpTheme.uiFont(-1f, Font.PLAIN)
            alignmentX = Component.LEFT_ALIGNMENT
            border = EmptyBorder(1, 0, 0, 0)
        }

        // Clicking label toggles the checkbox natively
        titleLbl.addMouseListener(object : java.awt.event.MouseAdapter() {
            override fun mouseClicked(e: java.awt.event.MouseEvent) {
                checkBox.doClick()
            }
        })

        textCol.add(titleLbl)
        textCol.add(descLbl)

        row.add(checkBox, BorderLayout.WEST)
        row.add(textCol, BorderLayout.CENTER)
        return row
    }

    private fun createMetricFieldCell(
        label: String,
        unit: String,
        field: JTextField,
        hint: String
    ): JPanel {
        val cell = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }

        val labelRow = JPanel(BorderLayout(4, 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            add(ThemedLabel(label, BurpTheme::textPrimary).apply {
                font = BurpTheme.uiFont(-0.5f, Font.BOLD)
            }, BorderLayout.WEST)
            add(ThemedLabel(unit, BurpTheme::textMuted).apply {
                font = BurpTheme.monoFont(-1.5f, Font.PLAIN)
            }, BorderLayout.EAST)
        }

        field.apply {
            font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
            alignmentX = Component.LEFT_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, 32)
            preferredSize = Dimension(120, 30)
        }

        val hintLbl = ThemedLabel(hint, BurpTheme::textMuted).apply {
            font = BurpTheme.uiFont(-1.5f, Font.PLAIN)
            alignmentX = Component.LEFT_ALIGNMENT
            border = EmptyBorder(3, 1, 0, 0)
        }

        cell.add(labelRow)
        cell.add(Box.createVerticalStrut(4))
        cell.add(field)
        cell.add(hintLbl)
        return cell
    }

    private fun createRuleFieldRow(label: String, field: JTextField, helper: String): JPanel {
        val block = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
        }

        val lbl = ThemedLabel(label, BurpTheme::textPrimary).apply {
            font = BurpTheme.uiFont(-0.5f, Font.BOLD)
            alignmentX = Component.LEFT_ALIGNMENT
        }

        field.apply {
            font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
            alignmentX = Component.LEFT_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, 32)
            preferredSize = Dimension(260, 30)
        }

        val helpLbl = ThemedLabel(helper, BurpTheme::textMuted).apply {
            font = BurpTheme.uiFont(-1.5f, Font.PLAIN)
            alignmentX = Component.LEFT_ALIGNMENT
            border = EmptyBorder(3, 1, 0, 0)
        }

        block.add(lbl)
        block.add(Box.createVerticalStrut(4))
        block.add(field)
        block.add(helpLbl)
        return block
    }

    private fun createStyledTextField(initialValue: String, onChange: (String) -> Unit): JTextField {
        val field = ThemedTextField(initialValue).apply {
            font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
            border = BurpTheme.dynamicRoundedBorder(radius = 6, padTop = 5, padLeft = 8, padBottom = 5, padRight = 8)
        }
        val listener = DebouncedDocumentListener(
            isPaused = { isUpdatingUI },
            onDebounced = { onChange(field.text.trim()) }
        )
        debounceListeners.add(listener)
        field.document.addDocumentListener(listener)
        return field
    }

    private fun createToggleCheckBox(initialValue: Boolean, onChange: (Boolean) -> Unit): JCheckBox {
        return JCheckBox().apply {
            isSelected = initialValue
            isOpaque = false
            isFocusPainted = false
            addActionListener {
                if (!isUpdatingUI) {
                    onChange(isSelected)
                }
            }
        }
    }

    // --- Import / Export / Reset Defaults ---

    private fun performInit() {
        val result = JOptionPane.showConfirmDialog(
            this,
            "Are you sure you want to reset all configurations to default?\nThis action cannot be undone.",
            "Confirm Reset",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE
        )

        if (result == JOptionPane.YES_OPTION) {
            try {
                val defaults = Configs()
                updateConfigSingleton(defaults)
                refreshUIFromConfig()
                dataPersistence.updateConfig()
                onQuickConfigChanged()
                JOptionPane.showMessageDialog(
                    this,
                    "Configuration reset to defaults.",
                    "Success",
                    JOptionPane.INFORMATION_MESSAGE
                )
            } catch (e: Exception) {
                e.printStackTrace()
                JOptionPane.showMessageDialog(this, "Reset failed: ${e.message}", "Error", JOptionPane.ERROR_MESSAGE)
            }
        }
    }

    private fun performExport() {
        val fileChooser = JFileChooser().apply {
            dialogTitle = "Export Config"
            selectedFile = File("SQLScout_Config.json")
            fileFilter = FileNameExtensionFilter("JSON Config", "json")
        }

        if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                val file = fileChooser.selectedFile
                val targetFile = if (file.name.endsWith(".json")) file else File("${file.path}.json")

                OutputStreamWriter(FileOutputStream(targetFile), StandardCharsets.UTF_8).use { writer ->
                    gson.toJson(configs, writer)
                }
                JOptionPane.showMessageDialog(this, "Export successful!", "Success", JOptionPane.INFORMATION_MESSAGE)
            } catch (e: Exception) {
                e.printStackTrace()
                JOptionPane.showMessageDialog(this, "Export failed: ${e.message}", "Error", JOptionPane.ERROR_MESSAGE)
            }
        }
    }

    private fun performImport() {
        val fileChooser = JFileChooser().apply {
            dialogTitle = "Import Config"
            fileFilter = FileNameExtensionFilter("JSON Config", "json")
        }

        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                InputStreamReader(FileInputStream(fileChooser.selectedFile), StandardCharsets.UTF_8).use { reader ->
                    val newConfig = gson.fromJson(reader, Configs::class.java)
                        ?: throw Exception("Failed to parse JSON")

                    updateConfigSingleton(newConfig)
                    refreshUIFromConfig()
                    dataPersistence.updateConfig()
                    onQuickConfigChanged()
                }
                JOptionPane.showMessageDialog(this, "Import successful!", "Success", JOptionPane.INFORMATION_MESSAGE)
            } catch (e: Exception) {
                e.printStackTrace()
                JOptionPane.showMessageDialog(this, "Import failed: ${e.message}", "Error", JOptionPane.ERROR_MESSAGE)
            }
        }
    }

    private fun updateConfigSingleton(newConfig: Configs) {
        configs.startUP = newConfig.startUP
        configs.isInScope = newConfig.isInScope
        configs.proxy = newConfig.proxy
        configs.repeater = newConfig.repeater
        configs.nullCheck = newConfig.nullCheck

        configs.maxAllowedParameterCount = newConfig.maxAllowedParameterCount
        configs.fixedIntervalTime = newConfig.fixedIntervalTime
        configs.randomCheckTimer = newConfig.randomCheckTimer
        configs.scanTimeout = newConfig.scanTimeout

        configs.neverScanRegex = newConfig.neverScanRegex ?: ""
        configs.nestedJsonParams = newConfig.nestedJsonParams ?: ""

        fun updateList(target: MutableList<String>, source: List<String>?) {
            if (source != null) {
                target.clear()
                target.addAll(source)
            }
        }

        updateList(configs.payloads, newConfig.payloads)
        updateList(configs.boringWords, newConfig.boringWords)
        updateList(configs.ignoreParams, newConfig.ignoreParams)
        updateList(configs.allowedMimeTypeMimeType, newConfig.allowedMimeTypeMimeType)
        updateList(configs.uninterestingType, newConfig.uninterestingType)
        updateList(configs.hiddenParams, newConfig.hiddenParams)
    }

    private fun refreshUIFromConfig() {
        SwingUtilities.invokeLater {
            debounceListeners.forEach { it.cancelPending() }
            isUpdatingUI = true
            try {
                cbStartUp.isSelected = configs.startUP
                cbOnlyScope.isSelected = configs.isInScope
                cbProxy.isSelected = configs.proxy
                cbRepeater.isSelected = configs.repeater
                cbNullCheck.isSelected = configs.nullCheck

                txtMaxParam.text = configs.maxAllowedParameterCount.toString()
                txtFixedInterval.text = configs.fixedIntervalTime.toString()
                txtRandomDelay.text = configs.randomCheckTimer.toString()
                txtScanTimeout.text = configs.scanTimeout.toString()
                txtNeverScanRegex.text = configs.neverScanRegex
                txtNestedJsonKey.text = configs.nestedJsonParams

                setWordlist("SQL Payloads", configs.payloads)
                setWordlist("Hidden Params", configs.hiddenParams)
                setWordlist("Boring Words", configs.boringWords)
                setWordlist("Ignore Params", configs.ignoreParams)
                setWordlist("MIME Types", configs.allowedMimeTypeMimeType)
                setWordlist("Skip Exts", configs.uninterestingType)
            } finally {
                isUpdatingUI = false
            }
        }
    }

    private fun setWordlist(key: String, values: List<String>) {
        val binding = wordlistBindings[key] ?: return
        binding.textArea.text = values.joinToString("\n")
        binding.textArea.caretPosition = 0
        binding.countPill.update(formatLineCount(values.size), BurpTheme.Severity.MUTED)
    }

    private fun formatLineCount(count: Int): String = if (count == 1) "1 line" else "$count lines"

    private fun loadRoundedIcon(size: Int): Icon? {
        return runCatching {
            val stream = javaClass.getResourceAsStream("/icon.jpeg") ?: return null
            val raw = ImageIO.read(stream) ?: return null
            val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val g2 = out.createGraphics()
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g2.clip = RoundRectangle2D.Float(0f, 0f, size.toFloat(), size.toFloat(), 8f, 8f)
            g2.drawImage(raw, 0, 0, size, size, null)
            g2.dispose()
            ImageIcon(out)
        }.getOrNull()
    }

    class DebouncedDocumentListener(
        private val isPaused: () -> Boolean,
        private val onImmediate: (() -> Unit)? = null,
        private val onDebounced: () -> Unit
    ) : DocumentListener {
        private var timer: Timer? = null

        fun cancelPending() {
            timer?.stop()
        }

        private fun trigger() {
            if (isPaused()) return
            onImmediate?.invoke()
            timer?.stop()
            timer = Timer(300) {
                if (!isPaused()) {
                    onDebounced()
                }
            }.apply {
                isRepeats = false
                start()
            }
        }

        override fun insertUpdate(e: DocumentEvent) = trigger()
        override fun removeUpdate(e: DocumentEvent) = trigger()
        override fun changedUpdate(e: DocumentEvent) = trigger()
    }
}
