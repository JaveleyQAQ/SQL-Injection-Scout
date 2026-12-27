package ui.components

import burp.api.montoya.ui.editor.HttpRequestEditor
import burp.api.montoya.ui.editor.HttpResponseEditor
import model.logentry.ModifiedLogDataModel
import model.logentry.ModifiedLogEntry
import ui.theme.BurpTheme
import ui.theme.PillCellRenderer
import java.awt.*
import javax.swing.*
import javax.swing.border.EmptyBorder
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.table.TableRowSorter

class ModifiedLogTable(
    private val modifiedLog: ModifiedLogEntry,
    private val requestView: HttpRequestEditor,
    private val responseView: HttpResponseEditor,
    private val onEntrySelected: ((ModifiedLogDataModel, Int) -> Unit)? = null
) : JTable(modifiedLog) {

    private val tableRowSorter = TableRowSorter(model)

    // Precompiled regex for fast mixed numeric sorting (supports integers and decimals like 0.24 / +1524)
    companion object {
        private val DIFF_NUM_REGEX = """[+-]?\s*\d+(?:\.\d+)?""".toRegex()
    }

    init {
        autoCreateRowSorter = false
        setupTableProperties()
        setupSorting()
        setupCellRenderers()
    }

    override fun updateUI() {
        super.updateUI()
        BurpTheme.styleTableDefaults(this)
    }

    private fun setupTableProperties() {
        BurpTheme.styleTableDefaults(this)
        autoResizeMode = AUTO_RESIZE_ALL_COLUMNS
        selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION

        columnModel.apply {
            getColumn(0).apply { minWidth = 26; preferredWidth = 32; maxWidth = 44 } // #
            getColumn(1).apply { minWidth = 64; preferredWidth = 96; maxWidth = 180 } // Parameter
            getColumn(2).apply { minWidth = 90; preferredWidth = 180; maxWidth = Int.MAX_VALUE } // Payload
            getColumn(3).apply { minWidth = 62; preferredWidth = 76; maxWidth = 110 } // Diff
            getColumn(4).apply { minWidth = 38; preferredWidth = 46; maxWidth = 58 } // Status
            getColumn(5).apply { minWidth = 44; preferredWidth = 54; maxWidth = 68 } // Time
        }
    }

    private fun setupSorting() {
        tableRowSorter.model = model
        for (i in 0 until columnCount) {
            tableRowSorter.setComparator(i) { o1, o2 ->
                compareMixedValues(o1?.toString().orEmpty(), o2?.toString().orEmpty())
            }
        }
        rowSorter = tableRowSorter
    }

    /**
     * Resets view sorting back to the model's color-priority order.
     */
    fun resetSortToDefault() {
        tableRowSorter.sortKeys = null
    }

    private fun compareMixedValues(s1: String, s2: String): Int {
        val num1 = extractNumber(s1)
        val num2 = extractNumber(s2)

        return when {
            num1 != null && num2 != null -> num1.compareTo(num2)
            num1 != null -> -1
            num2 != null -> 1
            else -> s1.compareTo(s2, ignoreCase = true)
        }
    }

    private fun extractNumber(s: String): Double? {
        return DIFF_NUM_REGEX.find(s)?.value?.replace(" ", "")?.toDoubleOrNull()
    }

    private fun getEntryAtModelRow(modelRow: Int): ModifiedLogDataModel? {
        val currentMD5 = modifiedLog.getCurrentMD5()
        return modifiedLog.getModifiedEntry(currentMD5, modelRow)
    }

    private fun severityForEntry(entry: ModifiedLogDataModel?): BurpTheme.Severity {
        if (entry == null) return BurpTheme.Severity.NONE
        val rawColor = entry.color.getOrNull(0)
        return BurpTheme.classifyModifiedSeverity(rawColor, entry.vulnerability, entry.diff)
    }

    private fun rowTintForModelRow(modelRow: Int): Color {
        val severity = severityForEntry(getEntryAtModelRow(modelRow))
        return when (severity) {
            BurpTheme.Severity.CRITICAL,
            BurpTheme.Severity.WARNING,
            BurpTheme.Severity.INTERESTING -> BurpTheme.severityColors(severity).rowTint

            else -> background
        }
    }

    private fun setupCellRenderers() {
        // Default renderer for #, Parameter, Payload, Status, Time
        val cellRenderer = object : DefaultTableCellRenderer() {
            private var accentBarColor: Color? = null

            override fun getTableCellRendererComponent(
                table: JTable,
                value: Any?,
                isSelected: Boolean,
                hasFocus: Boolean,
                row: Int,
                column: Int
            ): Component {
                super.getTableCellRendererComponent(table, value, isSelected, false, row, column)

                val modelRow = convertRowIndexToModel(row)
                val entry = getEntryAtModelRow(modelRow)
                val severity = severityForEntry(entry)
                val sevColors = BurpTheme.severityColors(severity)
                val isMuted = severity == BurpTheme.Severity.MUTED

                // 3px left semantic accent bar on leftmost column
                accentBarColor = if (
                    column == 0 && (
                        severity == BurpTheme.Severity.CRITICAL ||
                            severity == BurpTheme.Severity.WARNING ||
                            severity == BurpTheme.Severity.INTERESTING
                        )
                ) {
                    sevColors.accentBar
                } else {
                    null
                }

                background = if (isSelected) {
                    table.selectionBackground
                } else {
                    rowTintForModelRow(modelRow)
                }

                val defaultFg = if (isSelected) {
                    table.selectionForeground
                } else if (isMuted) {
                    BurpTheme.textMuted()
                } else {
                    table.foreground
                }

                when (column) {
                    0 -> { // #
                        horizontalAlignment = SwingConstants.RIGHT
                        font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                        foreground = if (isSelected) table.selectionForeground else BurpTheme.textMuted()
                        text = value?.toString().orEmpty()
                        toolTipText = null
                        border = EmptyBorder(0, 6, 0, 5)
                    }

                    1 -> { // Parameter
                        horizontalAlignment = SwingConstants.LEFT
                        font = BurpTheme.uiFont(0f, if (severity == BurpTheme.Severity.CRITICAL) Font.BOLD else Font.PLAIN)
                        foreground = defaultFg
                        val paramText = value?.toString().orEmpty()
                        text = paramText
                        toolTipText = paramText.ifBlank { null }
                        border = EmptyBorder(0, 6, 0, 6)
                    }

                    2 -> { // Payload
                        horizontalAlignment = SwingConstants.LEFT
                        font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                        foreground = defaultFg
                        val payloadText = value?.toString().orEmpty()
                        text = payloadText
                        toolTipText = payloadText.ifBlank { null }
                        border = EmptyBorder(0, 6, 0, 6)
                    }

                    4 -> { // Status
                        horizontalAlignment = SwingConstants.RIGHT
                        font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                        val code = value?.toString()?.toIntOrNull()
                        foreground = when {
                            isSelected -> table.selectionForeground
                            isMuted -> BurpTheme.textMuted()
                            code != null -> BurpTheme.statusTextColor(code)
                            else -> defaultFg
                        }
                        text = value?.toString().orEmpty()
                        toolTipText = null
                        border = EmptyBorder(0, 4, 0, 6)
                    }

                    5 -> { // Time
                        horizontalAlignment = SwingConstants.RIGHT
                        font = BurpTheme.monoFont(-0.5f, Font.PLAIN)
                        val rawTime = value?.toString().orEmpty().trim()
                        val isTimeAnomaly = rawTime.contains("🤔") || entry?.diff.equals("Time", ignoreCase = true)
                        val cleanTime = rawTime.replace("🤔", "").trim()
                        val numericTime = cleanTime.toDoubleOrNull()
                        text = when {
                            numericTime != null -> String.format("%.2fs", numericTime)
                            cleanTime.isNotEmpty() -> cleanTime
                            else -> "—"
                        }
                        foreground = when {
                            isSelected -> table.selectionForeground
                            isTimeAnomaly -> BurpTheme.severityColors(BurpTheme.Severity.CRITICAL).pillFg
                            isMuted -> BurpTheme.textMuted()
                            else -> BurpTheme.textSecondary()
                        }
                        toolTipText = if (isTimeAnomaly) "Time-based SQLi delay detected ($text)" else null
                        border = EmptyBorder(0, 4, 0, 6)
                    }

                    else -> {
                        horizontalAlignment = SwingConstants.LEFT
                        font = BurpTheme.uiFont(0f, Font.PLAIN)
                        foreground = defaultFg
                        border = EmptyBorder(0, 6, 0, 6)
                    }
                }

                return this
            }

            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                accentBarColor?.let { barColor ->
                    g.color = barColor
                    g.fillRect(0, 0, 3, height)
                }
            }
        }

        // Diff column pill badge renderer (col 3)
        val diffPillRenderer = PillCellRenderer(
            pillSpecProvider = { _, value, _, modelRow ->
                val rawDiff = value?.toString().orEmpty().trim()
                val entry = getEntryAtModelRow(modelRow)
                val severity = severityForEntry(entry)
                val sevColors = BurpTheme.severityColors(severity)
                val compactDiff = rawDiff.replace("+ ", "+").replace("- ", "-")
                val displayText = when {
                    compactDiff.equals("match boring", ignoreCase = true) -> "Boring"
                    else -> compactDiff
                }
                val showPill = severity != BurpTheme.Severity.NONE && displayText.isNotBlank()
                PillCellRenderer.PillRenderSpec(
                    text = displayText,
                    bg = sevColors.pillBg,
                    fg = sevColors.pillFg,
                    border = sevColors.pillBorder,
                    showPill = showPill,
                    tooltip = rawDiff.ifBlank { null }
                )
            },
            rowTintProvider = { _, modelRow -> rowTintForModelRow(modelRow) },
            alignment = SwingConstants.LEFT
        )

        setDefaultRenderer(Any::class.java, cellRenderer)
        columnModel.getColumn(0).cellRenderer = cellRenderer
        columnModel.getColumn(1).cellRenderer = cellRenderer
        columnModel.getColumn(2).cellRenderer = cellRenderer
        columnModel.getColumn(3).cellRenderer = diffPillRenderer
        columnModel.getColumn(4).cellRenderer = cellRenderer
        columnModel.getColumn(5).cellRenderer = cellRenderer
    }

    override fun changeSelection(viewRowIndex: Int, columnIndex: Int, toggle: Boolean, extend: Boolean) {
        if (viewRowIndex in 0 until rowCount) {
            val modelRow = convertRowIndexToModel(viewRowIndex)
            modifiedLog.setCurrentRowIndex(modelRow)

            val currentMD5 = modifiedLog.getCurrentMD5()
            val entry = modifiedLog.getModifiedEntry(currentMD5, modelRow)

            entry?.let {
                if (requestView.request != it.httpRequestResponse.request()) {
                    requestView.request = it.httpRequestResponse.request()
                    responseView.response = it.httpRequestResponse.response()
                }
                val searchExpr = it.diffString
                if (!searchExpr.isNullOrBlank()) {
                    responseView.setSearchExpression(searchExpr)
                }
                onEntrySelected?.invoke(it, modelRow + 1)
            }
        }
        super.changeSelection(viewRowIndex, columnIndex, toggle, extend)
    }
}
