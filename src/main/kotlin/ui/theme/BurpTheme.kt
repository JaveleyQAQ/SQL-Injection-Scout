package ui.theme

import burp.api.montoya.MontoyaApi
import burp.api.montoya.ui.Theme
import java.awt.*
import javax.swing.*
import javax.swing.border.AbstractBorder
import javax.swing.border.Border
import javax.swing.plaf.basic.BasicSplitPaneDivider
import javax.swing.plaf.basic.BasicSplitPaneUI
import kotlin.math.roundToInt

/**
 * Burp Suite 2026.12+ theme-aware palette, typography, and semantic color tokens.
 *
 * All colors are resolved dynamically from UIManager / FlatLaf look-and-feel tokens
 * so the extension seamlessly adapts to both Burp Light and Dark themes (including live switches).
 */
object BurpTheme {

    enum class Severity {
        CRITICAL,
        WARNING,
        INTERESTING,
        SCANNING,
        MUTED,
        NONE
    }

    data class SemanticColors(
        val rowTint: Color,
        val accentBar: Color,
        val pillBg: Color,
        val pillFg: Color,
        val pillBorder: Color
    )

    data class PillColors(
        val bg: Color,
        val fg: Color,
        val border: Color
    )

    private val COLOR_CRITICAL_SOFT = Color(255, 100, 100)

    @Volatile
    private var apiDisplayFont: Font? = null

    @Volatile
    private var apiEditorFont: Font? = null

    @Volatile
    private var apiThemeFallback: (() -> Theme?)? = null

    /** Optional override used only by standalone theme preview / tests. */
    @Volatile
    var forceDarkOverride: Boolean? = null

    fun installFromApi(api: MontoyaApi) {
        runCatching { apiDisplayFont = api.userInterface().currentDisplayFont() }
        runCatching { apiEditorFont = api.userInterface().currentEditorFont() }
        apiThemeFallback = { runCatching { api.userInterface().currentTheme() }.getOrNull() }
    }

    fun isDarkColor(color: Color): Boolean {
        val luminance = 0.299 * color.red + 0.587 * color.green + 0.114 * color.blue
        return luminance < 128.0
    }

    fun isDark(): Boolean {
        forceDarkOverride?.let { return it }
        val bg = UIManager.getColor("Panel.background")
            ?: UIManager.getColor("Table.background")
        if (bg != null) {
            return isDarkColor(bg)
        }
        return apiThemeFallback?.invoke() == Theme.DARK
    }

    // --- Core Surfaces & Borders ---

    fun panelBg(): Color =
        UIManager.getColor("Panel.background")
            ?: if (isDark()) Color(0x2B, 0x2D, 0x30) else Color(0xF5, 0xF6, 0xF7)

    fun surfaceBg(): Color =
        UIManager.getColor("Table.background")
            ?: UIManager.getColor("TextField.background")
            ?: if (isDark()) Color(0x1E, 0x1F, 0x22) else Color(0xFF, 0xFF, 0xFF)

    fun subtleSurfaceBg(): Color =
        if (isDark()) blend(surfaceBg(), panelBg(), 0.55f)
        else blend(panelBg(), surfaceBg(), 0.35f)

    fun headerBarBg(): Color =
        if (isDark()) blend(panelBg(), Color.BLACK, 0.12f)
        else blend(surfaceBg(), panelBg(), 0.22f)

    fun tableBg(): Color = surfaceBg()

    fun tableAltBg(): Color =
        if (isDark()) blend(tableBg(), Color.WHITE, 0.025f)
        else blend(tableBg(), Color.BLACK, 0.015f)

    fun tableFg(): Color =
        UIManager.getColor("Table.foreground") ?: textPrimary()

    fun tableSelectionBg(): Color =
        UIManager.getColor("Table.selectionBackground")
            ?: if (isDark()) Color(0x2E, 0x43, 0x6E) else Color(0xD4, 0xE2, 0xFF)

    fun tableSelectionFg(): Color =
        UIManager.getColor("Table.selectionForeground")
            ?: if (isDark()) Color(0xF3, 0xF5, 0xF7) else Color(0x11, 0x18, 0x27)

    fun tableHeaderBg(): Color =
        UIManager.getColor("TableHeader.background") ?: subtleSurfaceBg()

    fun tableHeaderFg(): Color =
        UIManager.getColor("TableHeader.foreground") ?: textSecondary()

    fun inputBg(): Color =
        UIManager.getColor("TextField.background") ?: surfaceBg()

    fun textPrimary(): Color =
        UIManager.getColor("Label.foreground")
            ?: if (isDark()) Color(0xE6, 0xE8, 0xEB) else Color(0x1F, 0x23, 0x28)

    fun textSecondary(): Color =
        blend(textPrimary(), panelBg(), if (isDark()) 0.32f else 0.36f)

    fun textMuted(): Color =
        blend(textPrimary(), panelBg(), if (isDark()) 0.52f else 0.52f)

    fun borderColor(): Color =
        UIManager.getColor("Component.borderColor")
            ?: UIManager.getColor("Separator.foreground")
            ?: if (isDark()) Color(0x3D, 0x41, 0x48) else Color(0xDA, 0xDF, 0xE6)

    fun hairlineColor(): Color =
        blend(borderColor(), tableBg(), if (isDark()) 0.45f else 0.40f)

    fun hoverBg(): Color =
        if (isDark()) blend(panelBg(), Color.WHITE, 0.07f)
        else blend(panelBg(), Color.BLACK, 0.05f)

    // --- Burp 2026.12+ Signature Accent ---

    fun accent(): Color =
        if (isDark()) Color(0xDE, 0x6B, 0x35) else Color(0xC6, 0x5D, 0x28)

    fun accentHover(): Color =
        if (isDark()) Color(0xE8, 0x7A, 0x46) else Color(0xB1, 0x50, 0x1F)

    fun accentSoftBg(): Color =
        if (isDark()) Color(0x46, 0x2B, 0x1E) else Color(0xFB, 0xED, 0xE5)

    fun accentSoftBorder(): Color =
        if (isDark()) Color(0x7B, 0x43, 0x28) else Color(0xEB, 0xB9, 0x9F)

    fun accentFgOnFill(): Color = Color(0xFF, 0xFF, 0xFF)

    // --- Semantic Severity Palette ---

    fun severityColors(severity: Severity): SemanticColors {
        val dark = isDark()
        return when (severity) {
            Severity.CRITICAL -> if (dark) {
                SemanticColors(
                    rowTint = Color(0x38, 0x20, 0x23),
                    accentBar = Color(0xEF, 0x53, 0x50),
                    pillBg = Color(0x4D, 0x22, 0x27),
                    pillFg = Color(0xFF, 0x9E, 0xA1),
                    pillBorder = Color(0x7C, 0x35, 0x3C)
                )
            } else {
                SemanticColors(
                    rowTint = Color(0xFD, 0xEE, 0xEE),
                    accentBar = Color(0xD1, 0x34, 0x38),
                    pillBg = Color(0xFA, 0xD8, 0xD9),
                    pillFg = Color(0x9C, 0x1C, 0x20),
                    pillBorder = Color(0xEF, 0xAD, 0xB0)
                )
            }

            Severity.WARNING -> if (dark) {
                SemanticColors(
                    rowTint = Color(0x36, 0x2B, 0x1B),
                    accentBar = Color(0xF5, 0x9E, 0x0B),
                    pillBg = Color(0x4A, 0x37, 0x18),
                    pillFg = Color(0xFC, 0xD3, 0x4D),
                    pillBorder = Color(0x78, 0x58, 0x23)
                )
            } else {
                SemanticColors(
                    rowTint = Color(0xFE, 0xF6, 0xE7),
                    accentBar = Color(0xD9, 0x77, 0x06),
                    pillBg = Color(0xFD, 0xE8, 0xC4),
                    pillFg = Color(0x92, 0x40, 0x0E),
                    pillBorder = Color(0xF3, 0xC6, 0x77)
                )
            }

            Severity.INTERESTING -> if (dark) {
                SemanticColors(
                    rowTint = Color(0x1C, 0x31, 0x25),
                    accentBar = Color(0x22, 0xC5, 0x5E),
                    pillBg = Color(0x1E, 0x3F, 0x2C),
                    pillFg = Color(0x86, 0xEF, 0xAC),
                    pillBorder = Color(0x2F, 0x66, 0x46)
                )
            } else {
                SemanticColors(
                    rowTint = Color(0xEC, 0xF8, 0xF1),
                    accentBar = Color(0x16, 0xA3, 0x4A),
                    pillBg = Color(0xD5, 0xF4, 0xE2),
                    pillFg = Color(0x16, 0x65, 0x34),
                    pillBorder = Color(0x9E, 0xDF, 0xB9)
                )
            }

            Severity.SCANNING -> if (dark) {
                SemanticColors(
                    rowTint = Color(0x1D, 0x2B, 0x3F),
                    accentBar = Color(0x60, 0xA5, 0xFA),
                    pillBg = Color(0x1E, 0x33, 0x52),
                    pillFg = Color(0x93, 0xC5, 0xFD),
                    pillBorder = Color(0x33, 0x55, 0x86)
                )
            } else {
                SemanticColors(
                    rowTint = Color(0xEF, 0xF6, 0xFF),
                    accentBar = Color(0x25, 0x63, 0xEB),
                    pillBg = Color(0xDB, 0xEA, 0xFE),
                    pillFg = Color(0x1D, 0x4E, 0xD8),
                    pillBorder = Color(0xA8, 0xC9, 0xFA)
                )
            }

            Severity.MUTED, Severity.NONE -> SemanticColors(
                rowTint = tableBg(),
                accentBar = Color(0, 0, 0, 0),
                pillBg = subtleSurfaceBg(),
                pillFg = textMuted(),
                pillBorder = borderColor()
            )
        }
    }

    /**
     * Classifies a ModifiedLogDataModel color/diff/vulnerability state into a semantic severity.
     * Preserves all existing ColorManager / ModifiedLoggerResponseHelper / HttpInterceptor color semantics.
     */
    fun classifyModifiedSeverity(
        color: Color?,
        vulnerability: Boolean,
        diff: String
    ): Severity = when {
        vulnerability ||
            diff.equals("Error", ignoreCase = true) ||
            diff.equals("Time", ignoreCase = true) ||
            color == Color.RED ||
            color == COLOR_CRITICAL_SOFT -> Severity.CRITICAL

        color == Color.ORANGE || color == Color.YELLOW -> Severity.WARNING
        color == Color.GREEN -> Severity.INTERESTING
        color == Color.LIGHT_GRAY ||
            diff.equals("same", ignoreCase = true) ||
            diff.equals("match boring", ignoreCase = true) -> Severity.MUTED

        else -> Severity.NONE
    }

    fun methodPillColors(method: String): PillColors {
        val dark = isDark()
        return when (method.uppercase()) {
            "GET" -> if (dark) {
                PillColors(Color(0x1E, 0x33, 0x52), Color(0x93, 0xC5, 0xFD), Color(0x31, 0x52, 0x82))
            } else {
                PillColors(Color(0xE0, 0xED, 0xFF), Color(0x1D, 0x4E, 0xD8), Color(0xB8, 0xD4, 0xFB))
            }

            "POST" -> if (dark) {
                PillColors(Color(0x47, 0x2A, 0x1C), Color(0xF6, 0xA8, 0x7E), Color(0x7A, 0x45, 0x2A))
            } else {
                PillColors(Color(0xFC, 0xEA, 0xE0), Color(0xB4, 0x4C, 0x19), Color(0xEC, 0xBF, 0xA7))
            }

            "PUT", "PATCH" -> if (dark) {
                PillColors(Color(0x42, 0x34, 0x1A), Color(0xFC, 0xD3, 0x4D), Color(0x6D, 0x53, 0x24))
            } else {
                PillColors(Color(0xFD, 0xF0, 0xD5), Color(0x92, 0x40, 0x0E), Color(0xEE, 0xCC, 0x8B))
            }

            "DELETE" -> if (dark) {
                PillColors(Color(0x4A, 0x22, 0x26), Color(0xFF, 0x9E, 0xA1), Color(0x78, 0x34, 0x3B))
            } else {
                PillColors(Color(0xFA, 0xDC, 0xDD), Color(0x9C, 0x1C, 0x20), Color(0xEC, 0xB3, 0xB5))
            }

            else -> PillColors(subtleSurfaceBg(), textSecondary(), borderColor())
        }
    }

    fun statusTextColor(statusCode: Int): Color {
        val dark = isDark()
        return when (statusCode) {
            in 500..599 -> if (dark) Color(0xFF, 0x8A, 0x8E) else Color(0xC4, 0x2B, 0x2F)
            in 400..499 -> if (dark) Color(0xF6, 0xBE, 0x64) else Color(0xB4, 0x53, 0x09)
            in 300..399 -> if (dark) Color(0x93, 0xC5, 0xFD) else Color(0x1D, 0x4E, 0xD8)
            in 200..299 -> tableFg()
            else -> textMuted()
        }
    }

    // --- Typography ---
    // Compact delta (-1.5pt) keeps Burp 2026.12 tables & toolbars dense and scannable (~11-12px effective)
    const val FONT_COMPACT_DELTA: Float = -1.5f
    const val TABLE_ROW_HEIGHT: Int = 22
    const val TABLE_HEADER_HEIGHT: Int = 23

    fun baseFont(): Font {
        return apiDisplayFont
            ?: UIManager.getFont("Label.font")
            ?: Font(Font.SANS_SERIF, Font.PLAIN, 13)
    }

    fun uiFont(sizeDelta: Float = 0f, style: Int = Font.PLAIN): Font {
        val base = baseFont()
        val size = (base.size2D + FONT_COMPACT_DELTA + sizeDelta).coerceAtLeast(9.5f)
        return base.deriveFont(style, size)
    }

    fun monoFont(sizeDelta: Float = 0f, style: Int = Font.PLAIN): Font {
        val base = apiEditorFont
            ?: UIManager.getFont("TextArea.font")
            ?: Font(Font.MONOSPACED, Font.PLAIN, baseFont().size)
        val size = (base.size2D + FONT_COMPACT_DELTA + sizeDelta).coerceAtLeast(9.5f)
        return Font(base.family, style, size.roundToInt()).deriveFont(style, size)
    }

    // --- Color Blending & Border Helpers ---

    fun blend(c1: Color, c2: Color, ratio: Float): Color {
        val r = ratio.coerceIn(0f, 1f)
        val inv = 1f - r
        return Color(
            (c1.red * inv + c2.red * r).roundToInt().coerceIn(0, 255),
            (c1.green * inv + c2.green * r).roundToInt().coerceIn(0, 255),
            (c1.blue * inv + c2.blue * r).roundToInt().coerceIn(0, 255)
        )
    }

    fun dynamicMatteBorder(top: Int, left: Int, bottom: Int, right: Int, colorProvider: () -> Color = ::borderColor): Border {
        return object : AbstractBorder() {
            override fun paintBorder(c: Component, g: Graphics, x: Int, y: Int, width: Int, height: Int) {
                g.color = colorProvider()
                if (top > 0) g.fillRect(x, y, width, top)
                if (bottom > 0) g.fillRect(x, y + height - bottom, width, bottom)
                if (left > 0) g.fillRect(x, y, left, height)
                if (right > 0) g.fillRect(x + width - right, y, right, height)
            }

            override fun getBorderInsets(c: Component?): Insets = Insets(top, left, bottom, right)
            override fun getBorderInsets(c: Component?, insets: Insets): Insets {
                insets.set(top, left, bottom, right)
                return insets
            }
        }
    }

    fun dynamicRoundedBorder(
        radius: Int = 6,
        padTop: Int = 5,
        padLeft: Int = 8,
        padBottom: Int = 5,
        padRight: Int = 8,
        colorProvider: () -> Color = ::borderColor
    ): Border {
        return object : AbstractBorder() {
            override fun paintBorder(c: Component, g: Graphics, x: Int, y: Int, width: Int, height: Int) {
                val g2 = g.create() as Graphics2D
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g2.color = colorProvider()
                g2.drawRoundRect(x, y, width - 1, height - 1, radius, radius)
                g2.dispose()
            }

            override fun getBorderInsets(c: Component?): Insets = Insets(padTop, padLeft, padBottom, padRight)
            override fun getBorderInsets(c: Component?, insets: Insets): Insets {
                insets.set(padTop, padLeft, padBottom, padRight)
                return insets
            }
        }
    }

    fun createCleanSplitPane(
        orientation: Int,
        first: Component,
        second: Component,
        resizeWeight: Double
    ): JSplitPane {
        val split = object : JSplitPane(orientation, true, first, second) {
            override fun updateUI() {
                super.updateUI()
                applyCleanDividerUI(this)
            }
        }
        split.resizeWeight = resizeWeight
        split.dividerSize = 5
        split.border = BorderFactory.createEmptyBorder()
        split.isContinuousLayout = true
        applyCleanDividerUI(split)
        return split
    }

    private fun applyCleanDividerUI(splitPane: JSplitPane) {
        splitPane.ui = object : BasicSplitPaneUI() {
            override fun createDefaultDivider(): BasicSplitPaneDivider {
                return object : BasicSplitPaneDivider(this) {
                    init {
                        border = BorderFactory.createEmptyBorder()
                    }

                    override fun paint(g: Graphics) {
                        val g2 = g.create() as Graphics2D
                        g2.color = panelBg()
                        g2.fillRect(0, 0, width, height)
                        g2.color = borderColor()
                        if (orientation == JSplitPane.HORIZONTAL_SPLIT) {
                            val cx = width / 2
                            g2.fillRect(cx, 0, 1, height)
                        } else {
                            val cy = height / 2
                            g2.fillRect(0, cy, width, 1)
                        }
                        g2.dispose()
                    }
                }
            }
        }
    }

    /**
     * Paints a crisp rounded pill badge using Java2D antialiasing.
     */
    fun paintPill(
        g2: Graphics2D,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        text: String,
        bg: Color,
        fg: Color,
        border: Color,
        font: Font,
        arc: Int = 10
    ) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

        g2.color = bg
        g2.fillRoundRect(x, y, w, h, arc, arc)
        g2.color = border
        g2.drawRoundRect(x, y, w - 1, h - 1, arc, arc)

        g2.font = font
        g2.color = fg
        val fm = g2.fontMetrics
        val tx = x + (w - fm.stringWidth(text)) / 2
        val ty = y + (h - fm.height) / 2 + fm.ascent
        g2.drawString(text, tx, ty)
    }

    fun styleTableDefaults(table: JTable) {
        table.rowHeight = TABLE_ROW_HEIGHT
        table.showVerticalLines = false
        table.showHorizontalLines = true
        table.intercellSpacing = Dimension(0, 1)
        table.gridColor = hairlineColor()
        table.background = tableBg()
        table.foreground = tableFg()
        table.selectionBackground = tableSelectionBg()
        table.selectionForeground = tableSelectionFg()
        table.fillsViewportHeight = true
        table.font = uiFont(0f, Font.PLAIN)

        table.tableHeader?.apply {
            reorderingAllowed = false
            font = uiFont(-0.5f, Font.BOLD)
            background = tableHeaderBg()
            foreground = tableHeaderFg()
            preferredSize = Dimension(preferredSize.width, TABLE_HEADER_HEIGHT)
            border = dynamicMatteBorder(0, 0, 1, 0)
        }
    }
}
