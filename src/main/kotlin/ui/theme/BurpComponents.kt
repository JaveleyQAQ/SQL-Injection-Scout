package ui.theme

import java.awt.*
import java.awt.event.*
import javax.swing.*
import javax.swing.border.EmptyBorder
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.table.DefaultTableCellRenderer

/**
 * Reusable Burp Suite 2026.12-styled Swing controls.
 */

/**
 * Primary Scan ON/PAUSED button rendered with Burp's signature burnt-orange active fill
 * and a clean neutral outlined state when paused.
 */
class BurpStatusToggleButton(
    private val activeLabel: String = "Scanning: ON",
    private val pausedLabel: String = "Scanning: PAUSED",
    initialActive: Boolean = true,
    private val onToggle: (Boolean) -> Unit
) : JToggleButton() {

    private var hovered = false

    init {
        isSelected = initialActive
        isOpaque = false
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        font = BurpTheme.uiFont(-0.5f, Font.BOLD)
        updateLabelAndSize()

        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                hovered = true
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hovered = false
                repaint()
            }
        })

        addActionListener {
            updateLabelAndSize()
            onToggle(isSelected)
        }
    }

    fun setSilentSelected(active: Boolean) {
        if (isSelected != active) {
            isSelected = active
            updateLabelAndSize()
            repaint()
        }
    }

    private fun updateLabelAndSize() {
        text = if (isSelected) activeLabel else pausedLabel
        revalidate()
        repaint()
    }

    override fun getPreferredSize(): Dimension {
        val f = BurpTheme.uiFont(-0.5f, Font.BOLD)
        val fm = getFontMetrics(f)
        val w = maxOf(fm.stringWidth(activeLabel), fm.stringWidth(pausedLabel)) + 28
        return Dimension(w, 22)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

        val arc = 6
        if (isSelected) {
            g2.color = if (hovered) BurpTheme.accentHover() else BurpTheme.accent()
            g2.fillRoundRect(0, 0, width, height, arc, arc)
        } else {
            g2.color = if (hovered) BurpTheme.hoverBg() else BurpTheme.surfaceBg()
            g2.fillRoundRect(0, 0, width, height, arc, arc)
            g2.color = BurpTheme.borderColor()
            g2.drawRoundRect(0, 0, width - 1, height - 1, arc, arc)
        }

        // Status indicator dot
        val dotSize = 6
        val dotX = 9
        val dotY = (height - dotSize) / 2
        if (isSelected) {
            g2.color = Color(0xFF, 0xFF, 0xFF, 235)
            g2.fillOval(dotX, dotY, dotSize, dotSize)
        } else {
            g2.color = BurpTheme.textMuted()
            g2.drawOval(dotX, dotY, dotSize - 1, dotSize - 1)
        }

        // Text
        val f = BurpTheme.uiFont(-0.5f, Font.BOLD)
        g2.font = f
        g2.color = if (isSelected) BurpTheme.accentFgOnFill() else BurpTheme.textSecondary()
        val fm = g2.fontMetrics
        val label = if (isSelected) activeLabel else pausedLabel
        val textX = dotX + dotSize + 5
        val textY = (height - fm.height) / 2 + fm.ascent
        g2.drawString(label, textX, textY)
        g2.dispose()
    }
}

/**
 * Compact toggle chip pill for Scope / Proxy / Repeater quick controls.
 */
class BurpChipToggle(
    private val label: String,
    initialSelected: Boolean,
    tooltip: String? = null,
    private val onToggle: (Boolean) -> Unit
) : JToggleButton(label) {

    private var hovered = false

    init {
        isSelected = initialSelected
        isOpaque = false
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        toolTipText = tooltip
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        font = BurpTheme.uiFont(-1f, Font.PLAIN)

        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                hovered = true
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hovered = false
                repaint()
            }
        })

        addActionListener {
            onToggle(isSelected)
            repaint()
        }
    }

    fun setSilentSelected(selected: Boolean) {
        if (isSelected != selected) {
            isSelected = selected
            repaint()
        }
    }

    override fun getPreferredSize(): Dimension {
        val f = BurpTheme.uiFont(-0.5f, Font.BOLD)
        val fm = getFontMetrics(f)
        return Dimension(fm.stringWidth(label) + 25, 21)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

        val arc = 10
        val bg = when {
            isSelected && hovered -> BurpTheme.blend(BurpTheme.accentSoftBg(), BurpTheme.accent(), 0.14f)
            isSelected -> BurpTheme.accentSoftBg()
            hovered -> BurpTheme.hoverBg()
            else -> BurpTheme.surfaceBg()
        }
        val border = if (isSelected) BurpTheme.accentSoftBorder() else BurpTheme.borderColor()
        val fg = if (isSelected) BurpTheme.accent() else BurpTheme.textSecondary()

        g2.color = bg
        g2.fillRoundRect(0, 0, width, height, arc, arc)
        g2.color = border
        g2.drawRoundRect(0, 0, width - 1, height - 1, arc, arc)

        // Small check mark or empty circle
        val cx = 7
        val cy = height / 2
        if (isSelected) {
            g2.color = BurpTheme.accent()
            g2.stroke = BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g2.drawLine(cx, cy, cx + 2, cy + 2)
            g2.drawLine(cx + 2, cy + 2, cx + 6, cy - 2)
        } else {
            g2.color = BurpTheme.textMuted()
            g2.drawOval(cx + 1, cy - 2, 5, 5)
        }

        val f = BurpTheme.uiFont(-0.5f, if (isSelected) Font.BOLD else Font.PLAIN)
        g2.font = f
        g2.color = fg
        val fm = g2.fontMetrics
        val tx = 18
        val ty = (height - fm.height) / 2 + fm.ascent
        g2.drawString(label, tx, ty)
        g2.dispose()
    }
}

/**
 * Filter pill with live item count badge (All / SQL Error / Interesting / Scanning / Skipped).
 */
class BurpFilterPill(
    private val label: String,
    private val severity: BurpTheme.Severity? = null,
    initialSelected: Boolean = false,
    private val onClick: () -> Unit
) : JToggleButton() {

    private var count: Int = 0
    private var hovered = false

    init {
        isSelected = initialSelected
        isOpaque = false
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)

        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                hovered = true
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hovered = false
                repaint()
            }
        })

        addActionListener { onClick() }
    }

    fun setCount(newCount: Int) {
        if (count != newCount) {
            count = newCount
            revalidate()
            repaint()
        }
    }

    override fun getPreferredSize(): Dimension {
        val labelFont = BurpTheme.uiFont(-0.5f, Font.BOLD)
        val countFont = BurpTheme.monoFont(-1.5f, Font.PLAIN)
        val labelW = getFontMetrics(labelFont).stringWidth(label)
        val countW = getFontMetrics(countFont).stringWidth(count.toString())
        val dotExtra = if (severity != null && severity != BurpTheme.Severity.MUTED && severity != BurpTheme.Severity.NONE) 9 else 0
        return Dimension(12 + dotExtra + labelW + 5 + maxOf(countW + 6, 15) + 6, 20)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

        val arc = 10
        val sevColors = severity?.let { BurpTheme.severityColors(it) }
        val activeBg = when {
            sevColors != null && severity != BurpTheme.Severity.MUTED && severity != BurpTheme.Severity.NONE -> sevColors.pillBg
            else -> BurpTheme.accentSoftBg()
        }
        val activeBorder = when {
            sevColors != null && severity != BurpTheme.Severity.MUTED && severity != BurpTheme.Severity.NONE -> sevColors.pillBorder
            else -> BurpTheme.accentSoftBorder()
        }
        val activeFg = when {
            sevColors != null && severity != BurpTheme.Severity.MUTED && severity != BurpTheme.Severity.NONE -> sevColors.pillFg
            else -> BurpTheme.accent()
        }

        val bg = when {
            isSelected -> activeBg
            hovered -> BurpTheme.hoverBg()
            else -> Color(0, 0, 0, 0)
        }
        val border = when {
            isSelected -> activeBorder
            hovered -> BurpTheme.borderColor()
            else -> Color(0, 0, 0, 0)
        }

        if (bg.alpha > 0) {
            g2.color = bg
            g2.fillRoundRect(0, 0, width, height, arc, arc)
        }
        if (border.alpha > 0) {
            g2.color = border
            g2.drawRoundRect(0, 0, width - 1, height - 1, arc, arc)
        }

        var cursorX = 8
        if (sevColors != null && severity != BurpTheme.Severity.MUTED && severity != BurpTheme.Severity.NONE) {
            val dotSize = 5
            g2.color = if (count > 0 || isSelected) sevColors.accentBar else BurpTheme.textMuted()
            g2.fillOval(cursorX, (height - dotSize) / 2, dotSize, dotSize)
            cursorX += dotSize + 4
        }

        val labelFont = BurpTheme.uiFont(-0.5f, if (isSelected) Font.BOLD else Font.PLAIN)
        g2.font = labelFont
        val fm = g2.fontMetrics
        g2.color = if (isSelected) activeFg else BurpTheme.textSecondary()
        g2.drawString(label, cursorX, (height - fm.height) / 2 + fm.ascent)
        cursorX += fm.stringWidth(label) + 4

        // Subtle count text/chip
        val countStr = count.toString()
        val countFont = BurpTheme.monoFont(-1.5f, if (count > 0 && severity == BurpTheme.Severity.CRITICAL) Font.BOLD else Font.PLAIN)
        g2.font = countFont
        val cfm = g2.fontMetrics
        val badgeW = maxOf(cfm.stringWidth(countStr) + 6, 15)
        val badgeH = 14
        val badgeY = (height - badgeH) / 2

        if (isSelected) {
            g2.color = BurpTheme.blend(activeFg, activeBg, 0.84f)
            g2.fillRoundRect(cursorX, badgeY, badgeW, badgeH, 7, 7)
        }

        g2.color = when {
            isSelected -> activeFg
            count > 0 && sevColors != null && severity == BurpTheme.Severity.CRITICAL -> sevColors.pillFg
            count > 0 -> BurpTheme.textSecondary()
            else -> BurpTheme.textMuted()
        }
        val cx = cursorX + (badgeW - cfm.stringWidth(countStr)) / 2
        val cy = badgeY + (badgeH - cfm.height) / 2 + cfm.ascent
        g2.drawString(countStr, cx, cy)
        g2.dispose()
    }
}

/**
 * Clean native-styled outlined action button (Clear, Send to Repeater, Import, Export, Reset Defaults).
 */
class BurpActionButton(
    label: String,
    private val style: ButtonStyle = ButtonStyle.OUTLINED,
    tooltip: String? = null,
    private val leadingIcon: Icon? = null,
    private val buttonHeight: Int = 22,
    onClick: (() -> Unit)? = null
) : JButton(label) {

    enum class ButtonStyle {
        OUTLINED,
        ACCENT,
        DANGER_OUTLINED
    }

    private var hovered = false

    init {
        isOpaque = false
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        toolTipText = tooltip
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        font = BurpTheme.uiFont(-0.5f, Font.PLAIN)

        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                hovered = true
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hovered = false
                repaint()
            }
        })

        if (onClick != null) {
            addActionListener { onClick() }
        }
    }

    override fun getPreferredSize(): Dimension {
        val f = BurpTheme.uiFont(-0.5f, if (style == ButtonStyle.ACCENT) Font.BOLD else Font.PLAIN)
        val fm = getFontMetrics(f)
        val iconW = leadingIcon?.let { it.iconWidth + if (text.isNotEmpty()) 5 else 0 } ?: 0
        val textW = if (text.isNotEmpty()) fm.stringWidth(text) else 0
        return Dimension(textW + iconW + 16, buttonHeight)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

        val arc = 6
        val enabled = isEnabled
        val critical = BurpTheme.severityColors(BurpTheme.Severity.CRITICAL)

        val bg: Color
        val border: Color
        val fg: Color
        when (style) {
            ButtonStyle.ACCENT -> {
                bg = when {
                    !enabled -> BurpTheme.subtleSurfaceBg()
                    hovered -> BurpTheme.accentHover()
                    else -> BurpTheme.accent()
                }
                border = if (!enabled) BurpTheme.borderColor() else bg
                fg = if (!enabled) BurpTheme.textMuted() else BurpTheme.accentFgOnFill()
            }

            ButtonStyle.DANGER_OUTLINED -> {
                bg = when {
                    !enabled -> BurpTheme.subtleSurfaceBg()
                    hovered -> critical.pillBg
                    else -> BurpTheme.surfaceBg()
                }
                border = if (!enabled) BurpTheme.borderColor() else critical.pillBorder
                fg = if (!enabled) BurpTheme.textMuted() else critical.pillFg
            }

            ButtonStyle.OUTLINED -> {
                bg = when {
                    !enabled -> BurpTheme.subtleSurfaceBg()
                    hovered -> BurpTheme.hoverBg()
                    else -> BurpTheme.surfaceBg()
                }
                border = BurpTheme.borderColor()
                fg = if (!enabled) BurpTheme.textMuted() else BurpTheme.textPrimary()
            }
        }

        g2.color = bg
        g2.fillRoundRect(0, 0, width, height, arc, arc)
        g2.color = border
        g2.drawRoundRect(0, 0, width - 1, height - 1, arc, arc)

        val f = BurpTheme.uiFont(-0.5f, if (style == ButtonStyle.ACCENT) Font.BOLD else Font.PLAIN)
        g2.font = f
        g2.color = fg
        val fm = g2.fontMetrics
        val iconW = leadingIcon?.iconWidth ?: 0
        val gap = if (leadingIcon != null && text.isNotEmpty()) 5 else 0
        val totalW = iconW + gap + if (text.isNotEmpty()) fm.stringWidth(text) else 0
        var drawX = (width - totalW) / 2

        leadingIcon?.let { icon ->
            val iy = (height - icon.iconHeight) / 2
            icon.paintIcon(this, g2, drawX, iy)
            drawX += icon.iconWidth + gap
        }

        if (text.isNotEmpty()) {
            val ty = (height - fm.height) / 2 + fm.ascent
            g2.drawString(text, drawX, ty)
        }
        g2.dispose()
    }
}

/**
 * Burp 2026.12 underline navigation tab button.
 */
class BurpUnderlineTabButton(
    private val label: String,
    initialSelected: Boolean = false,
    private val onClick: () -> Unit
) : JToggleButton(label) {

    private var hovered = false

    init {
        isSelected = initialSelected
        isOpaque = false
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)

        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                hovered = true
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hovered = false
                repaint()
            }
        })

        addActionListener { onClick() }
    }

    override fun getPreferredSize(): Dimension {
        val f = BurpTheme.uiFont(0f, Font.BOLD)
        val fm = getFontMetrics(f)
        return Dimension(fm.stringWidth(label) + 20, 28)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

        if (hovered && !isSelected) {
            g2.color = BurpTheme.hoverBg()
            g2.fillRoundRect(2, 3, width - 4, height - 6, 5, 5)
        }

        val f = BurpTheme.uiFont(0f, if (isSelected) Font.BOLD else Font.PLAIN)
        g2.font = f
        g2.color = when {
            isSelected -> BurpTheme.textPrimary()
            hovered -> BurpTheme.textPrimary()
            else -> BurpTheme.textSecondary()
        }
        val fm = g2.fontMetrics
        val tx = (width - fm.stringWidth(label)) / 2
        val ty = (height - fm.height) / 2 + fm.ascent - 1
        g2.drawString(label, tx, ty)

        if (isSelected) {
            g2.color = BurpTheme.accent()
            g2.fillRoundRect(5, height - 2, width - 10, 2, 2, 2)
        }
        g2.dispose()
    }
}

/**
 * Instant search input with vector magnifying glass, placeholder hint, and inline clear button.
 */
class BurpSearchField(
    private val placeholder: String = "Search host, path...",
    private val onTextChange: (String) -> Unit
) : JPanel(BorderLayout(4, 0)) {

    private var focused = false
    private var clearBtn: JButton? = null
    val textField: JTextField

    init {
        isOpaque = false
        border = EmptyBorder(1, 6, 1, 3)
        preferredSize = Dimension(195, 22)
        minimumSize = Dimension(120, 22)

        val searchIcon = JLabel(SearchMagnifierIcon()).apply {
            border = EmptyBorder(0, 0, 0, 2)
        }

        textField = object : JTextField() {
            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                if (text.isEmpty() && !hasFocus()) {
                    val g2 = g.create() as Graphics2D
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                    g2.color = BurpTheme.textMuted()
                    g2.font = font
                    val fm = g2.fontMetrics
                    val y = (height - fm.height) / 2 + fm.ascent
                    g2.drawString(placeholder, insets.left + 1, y)
                    g2.dispose()
                }
            }
        }.apply {
            isOpaque = false
            border = EmptyBorder(1, 2, 1, 2)
            font = BurpTheme.uiFont(-0.5f, Font.PLAIN)
            foreground = BurpTheme.textPrimary()
            caretColor = BurpTheme.textPrimary()
            putClientProperty("JTextField.placeholderText", placeholder)
            addFocusListener(object : FocusAdapter() {
                override fun focusGained(e: FocusEvent) {
                    focused = true
                    this@BurpSearchField.repaint()
                }

                override fun focusLost(e: FocusEvent) {
                    focused = false
                    this@BurpSearchField.repaint()
                }
            })
        }

        val btnClear = JButton("×").apply {
            isOpaque = false
            isContentAreaFilled = false
            isBorderPainted = false
            isFocusPainted = false
            isVisible = false
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            font = BurpTheme.uiFont(0.5f, Font.BOLD)
            foreground = BurpTheme.textMuted()
            preferredSize = Dimension(16, 16)
            toolTipText = "Clear search"
            addActionListener {
                textField.text = ""
                textField.requestFocusInWindow()
            }
        }
        clearBtn = btnClear

        textField.document.addDocumentListener(object : DocumentListener {
            private fun notifyChange() {
                val query = textField.text
                btnClear.isVisible = query.isNotEmpty()
                onTextChange(query)
            }

            override fun insertUpdate(e: DocumentEvent) = notifyChange()
            override fun removeUpdate(e: DocumentEvent) = notifyChange()
            override fun changedUpdate(e: DocumentEvent) = notifyChange()
        })

        add(searchIcon, BorderLayout.WEST)
        add(textField, BorderLayout.CENTER)
        add(btnClear, BorderLayout.EAST)
    }

    var text: String
        get() = textField.text
        set(value) {
            textField.text = value
        }

    override fun updateUI() {
        super.updateUI()
        // Safe during super() construction before Kotlin fields are initialized
        if (clearBtn != null) {
            textField.foreground = BurpTheme.textPrimary()
            textField.caretColor = BurpTheme.textPrimary()
            clearBtn?.foreground = BurpTheme.textMuted()
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.color = BurpTheme.inputBg()
        g2.fillRoundRect(0, 0, width, height, 8, 8)
        g2.color = if (focused) BurpTheme.accent() else BurpTheme.borderColor()
        g2.drawRoundRect(0, 0, width - 1, height - 1, 8, 8)
        g2.dispose()
    }
}

/**
 * Lightweight section header above tables (e.g. "Requests [12]" or "Fuzz Results [8] · GET /product?id=1").
 */
class BurpSectionHeader(
    title: String
) : JPanel(BorderLayout(8, 0)) {

    private var titleLabel: JLabel? = null
    private val countBadge: BurpInlinePill
    private var contextLabel: JLabel? = null

    init {
        isOpaque = true
        background = BurpTheme.subtleSurfaceBg()
        border = BorderFactory.createCompoundBorder(
            BurpTheme.dynamicMatteBorder(0, 0, 1, 0),
            EmptyBorder(5, 10, 5, 10)
        )
        preferredSize = Dimension(100, 30)

        val left = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
        }

        val lblTitle = JLabel(title).apply {
            font = BurpTheme.uiFont(-0.5f, Font.BOLD)
            foreground = BurpTheme.textPrimary()
        }
        titleLabel = lblTitle

        countBadge = BurpInlinePill("0", BurpTheme.Severity.MUTED)

        left.add(lblTitle)
        left.add(countBadge)

        val lblContext = JLabel("").apply {
            font = BurpTheme.monoFont(-1f, Font.PLAIN)
            foreground = BurpTheme.textSecondary()
            horizontalAlignment = SwingConstants.RIGHT
        }
        contextLabel = lblContext

        add(left, BorderLayout.WEST)
        add(lblContext, BorderLayout.CENTER)
    }

    fun setCountText(text: String, severity: BurpTheme.Severity = BurpTheme.Severity.MUTED) {
        countBadge.update(text, severity)
    }

    fun setContext(text: String, fullTooltip: String? = null) {
        contextLabel?.text = text
        contextLabel?.toolTipText = fullTooltip ?: text.ifBlank { null }
    }

    override fun updateUI() {
        super.updateUI()
        background = BurpTheme.subtleSurfaceBg()
        titleLabel?.foreground = BurpTheme.textPrimary()
        contextLabel?.foreground = BurpTheme.textSecondary()
    }
}

/**
 * Compact inline pill badge component (for version tag, counts, inspector status).
 */
class BurpInlinePill(
    initialText: String,
    private var severity: BurpTheme.Severity = BurpTheme.Severity.MUTED,
    private var useAccent: Boolean = false
) : JComponent() {

    var text: String = initialText
        private set

    init {
        isOpaque = false
    }

    fun update(newText: String, newSeverity: BurpTheme.Severity = severity, accent: Boolean = useAccent) {
        text = newText
        severity = newSeverity
        useAccent = accent
        isVisible = newText.isNotBlank()
        revalidate()
        repaint()
    }

    override fun getPreferredSize(): Dimension {
        if (text.isBlank()) return Dimension(0, 0)
        val f = BurpTheme.uiFont(-2f, Font.BOLD)
        val fm = getFontMetrics(f)
        return Dimension(fm.stringWidth(text) + 14, 19)
    }

    override fun paintComponent(g: Graphics) {
        if (text.isBlank()) return
        val g2 = g.create() as Graphics2D
        val f = BurpTheme.uiFont(-2f, Font.BOLD)
        val bg: Color
        val fg: Color
        val border: Color
        if (useAccent) {
            bg = BurpTheme.accentSoftBg()
            fg = BurpTheme.accent()
            border = BurpTheme.accentSoftBorder()
        } else {
            val sc = BurpTheme.severityColors(severity)
            bg = sc.pillBg
            fg = sc.pillFg
            border = sc.pillBorder
        }
        BurpTheme.paintPill(g2, 0, 0, width, height, text, bg, fg, border, f, arc = 10)
        g2.dispose()
    }
}

/**
 * Theme-aware bordered section card used in Settings.
 */
class BurpCardPanel(
    title: String,
    subtitle: String? = null
) : JPanel(BorderLayout()) {

    val bodyPanel: JPanel
    private var titleLabel: JLabel? = null
    private var subtitleLabel: JLabel? = null

    init {
        isOpaque = false
        border = EmptyBorder(14, 16, 14, 16)

        val header = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            border = EmptyBorder(0, 0, 10, 0)
        }

        val lblTitle = JLabel(title).apply {
            font = BurpTheme.uiFont(0.5f, Font.BOLD)
            foreground = BurpTheme.textPrimary()
            alignmentX = Component.LEFT_ALIGNMENT
        }
        titleLabel = lblTitle
        header.add(lblTitle)

        if (!subtitle.isNullOrBlank()) {
            subtitleLabel = JLabel(subtitle).apply {
                font = BurpTheme.uiFont(-1f, Font.PLAIN)
                foreground = BurpTheme.textMuted()
                alignmentX = Component.LEFT_ALIGNMENT
                border = EmptyBorder(2, 0, 0, 0)
            }
            header.add(subtitleLabel)
        }

        bodyPanel = JPanel().apply {
            isOpaque = false
        }

        add(header, BorderLayout.NORTH)
        add(bodyPanel, BorderLayout.CENTER)
    }

    override fun updateUI() {
        super.updateUI()
        titleLabel?.foreground = BurpTheme.textPrimary()
        subtitleLabel?.foreground = BurpTheme.textMuted()
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.color = BurpTheme.surfaceBg()
        g2.fillRoundRect(0, 0, width, height, 10, 10)
        g2.color = BurpTheme.borderColor()
        g2.drawRoundRect(0, 0, width - 1, height - 1, 10, 10)
        g2.dispose()
    }
}

/**
 * Reusable pill cell renderer for table columns (Method, Flag, Diff).
 */
class PillCellRenderer(
    private val pillSpecProvider: (table: JTable, value: Any?, row: Int, modelRow: Int) -> PillRenderSpec,
    private val rowTintProvider: ((table: JTable, modelRow: Int) -> Color?)? = null,
    private val alignment: Int = SwingConstants.LEFT
) : DefaultTableCellRenderer() {

    data class PillRenderSpec(
        val text: String,
        val bg: Color,
        val fg: Color,
        val border: Color,
        val showPill: Boolean = true,
        val tooltip: String? = null
    )

    private var currentSpec: PillRenderSpec? = null
    private var currentSelected = false

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        super.getTableCellRendererComponent(table, "", isSelected, false, row, column)
        currentSelected = isSelected
        val modelRow = table.convertRowIndexToModel(row)
        currentSpec = pillSpecProvider(table, value, row, modelRow)
        toolTipText = currentSpec?.tooltip ?: currentSpec?.text?.ifBlank { null }
        background = if (isSelected) {
            table.selectionBackground
        } else {
            rowTintProvider?.invoke(table, modelRow) ?: table.background
        }
        foreground = if (isSelected) table.selectionForeground else table.foreground
        border = EmptyBorder(0, 6, 0, 6)
        return this
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.color = background
        g2.fillRect(0, 0, width, height)

        val spec = currentSpec
        if (spec != null && spec.text.isNotBlank()) {
            val pillFont = BurpTheme.uiFont(-1f, Font.BOLD)
            g2.font = pillFont
            val fm = g2.fontMetrics
            if (spec.showPill) {
                val maxPillW = (width - 8).coerceAtLeast(22)
                val display = ellipsize(spec.text, fm, maxPillW - 10)
                val pillW = (fm.stringWidth(display) + 10).coerceAtMost(maxPillW)
                val pillH = 16
                val py = (height - pillH) / 2
                val px = when (alignment) {
                    SwingConstants.CENTER -> (width - pillW) / 2
                    SwingConstants.RIGHT -> (width - pillW - 5).coerceAtLeast(4)
                    else -> 5
                }
                BurpTheme.paintPill(g2, px, py, pillW, pillH, display, spec.bg, spec.fg, spec.border, pillFont, arc = 8)
            } else {
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g2.color = if (currentSelected) foreground else spec.fg
                val display = ellipsize(spec.text, fm, (width - 12).coerceAtLeast(16))
                val ty = (height - fm.height) / 2 + fm.ascent
                val tx = when (alignment) {
                    SwingConstants.CENTER -> (width - fm.stringWidth(display)) / 2
                    SwingConstants.RIGHT -> (width - fm.stringWidth(display) - 8).coerceAtLeast(4)
                    else -> 8
                }
                g2.drawString(display, tx, ty)
            }
        }
        g2.dispose()
    }

    private fun ellipsize(text: String, fm: FontMetrics, maxW: Int): String {
        if (fm.stringWidth(text) <= maxW) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && fm.stringWidth(text.substring(0, end) + ellipsis) > maxW) {
            end--
        }
        return text.substring(0, end) + ellipsis
    }
}

/**
 * Clean vector icons drawn with Java2D so they look crisp at any HiDPI scale and adapt to Light/Dark themes.
 */
class SearchMagnifierIcon : Icon {
    override fun getIconWidth(): Int = 12
    override fun getIconHeight(): Int = 12

    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.color = BurpTheme.textMuted()
        g2.stroke = BasicStroke(1.35f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g2.drawOval(x + 1, y + 1, 7, 7)
        g2.drawLine(x + 7, y + 7, x + 10, y + 10)
        g2.dispose()
    }
}

class SplitLayoutIcon(private val isHorizontalSplit: () -> Boolean) : Icon {
    override fun getIconWidth(): Int = 12
    override fun getIconHeight(): Int = 12

    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.color = BurpTheme.textSecondary()
        g2.stroke = BasicStroke(1.15f)
        g2.drawRoundRect(x + 1, y + 1, 9, 9, 2, 2)
        if (isHorizontalSplit()) {
            // Currently side-by-side; icon shows vertical divider
            g2.drawLine(x + 5, y + 1, x + 5, y + 10)
        } else {
            // Currently top-bottom; icon shows horizontal divider
            g2.drawLine(x + 1, y + 5, x + 10, y + 5)
        }
        g2.dispose()
    }
}

/**
 * Theme-aware label that automatically refreshes its foreground on Look-and-Feel / Burp theme switches.
 */
class ThemedLabel(
    text: String = "",
    private val colorProvider: () -> Color = BurpTheme::textPrimary
) : JLabel(text) {
    init {
        foreground = colorProvider()
    }

    override fun updateUI() {
        super.updateUI()
        // colorProvider is initialized after super() during construction
        @Suppress("SENSELESS_COMPARISON")
        if (colorProvider != null) {
            foreground = colorProvider()
        }
    }
}

/**
 * Theme-aware single-line input that stays synced with Light/Dark theme changes.
 */
class ThemedTextField(initialText: String = "") : JTextField(initialText) {
    init {
        applyColors()
    }

    private fun applyColors() {
        background = BurpTheme.inputBg()
        foreground = BurpTheme.textPrimary()
        caretColor = BurpTheme.textPrimary()
    }

    override fun updateUI() {
        super.updateUI()
        applyColors()
    }
}

/**
 * Theme-aware multi-line monospace editor that stays synced with Light/Dark theme changes.
 */
class ThemedTextArea(initialText: String = "") : JTextArea(initialText) {
    init {
        applyColors()
    }

    private fun applyColors() {
        background = BurpTheme.inputBg()
        foreground = BurpTheme.textPrimary()
        caretColor = BurpTheme.textPrimary()
    }

    override fun updateUI() {
        super.updateUI()
        applyColors()
    }
}

