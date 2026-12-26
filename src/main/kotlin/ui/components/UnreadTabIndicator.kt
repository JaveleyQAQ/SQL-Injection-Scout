package ui.components

import java.awt.Color
import java.awt.Component
import java.awt.event.HierarchyEvent
import javax.swing.JTabbedPane
import javax.swing.SwingUtilities

/**
 * 将扩展的 Burp Suite Tab 标记为“未读”：
 * 发现漏洞时给 Tab 标题追加红点并高亮，用户切换到该 Tab 后自动清除。
 */
class UnreadTabIndicator(
    private val baseTitle: String,
    private val highlightColor: Color = Color(255, 82, 82)
) {
    private var tabbedPane: JTabbedPane? = null
    private var tabIndex: Int = -1
    private var originalForeground: Color? = null
    private var unreadCount: Int = 0
    private var pendingUnread: Boolean = false
    private var attachedComponent: Component? = null

    /**
     * 在 registerSuiteTab 之后调用，传入注册给 Burp 的根组件。
     */
    fun attach(component: Component) {
        attachedComponent = component
        component.addHierarchyListener { event ->
            if ((event.changeFlags and HierarchyEvent.PARENT_CHANGED.toLong()) != 0L) {
                SwingUtilities.invokeLater { tryAttach() }
            }
        }
        SwingUtilities.invokeLater { tryAttach() }
    }

    private fun tryAttach() {
        if (tabbedPane != null) return
        val component = attachedComponent ?: return
        val pane = SwingUtilities.getAncestorOfClass(JTabbedPane::class.java, component) as? JTabbedPane ?: return

        var tabComponent: Component? = component
        while (tabComponent != null && tabComponent.parent !== pane) {
            tabComponent = tabComponent.parent
        }
        val index = tabComponent?.let { pane.indexOfComponent(it) } ?: -1
        if (index < 0) return

        tabbedPane = pane
        tabIndex = index
        originalForeground = runCatching { pane.getForegroundAt(index) }.getOrNull()

        pane.addChangeListener {
            if (pane.selectedIndex == index) {
                clearUnread()
            }
        }

        if (pendingUnread) {
            pendingUnread = false
            if (pane.selectedIndex != index) {
                unreadCount++
                applyUnreadStyle(pane, index)
            }
        }
    }

    /**
     * 可以在任意线程调用：发现漏洞时标记 Tab 为未读。
     */
    fun markUnread() {
        SwingUtilities.invokeLater {
            val pane = tabbedPane
            if (pane == null) {
                pendingUnread = true
                return@invokeLater
            }
            val index = tabIndex
            // 用户当前就在该 Tab，直接视为已读
            if (index < 0 || pane.selectedIndex == index) return@invokeLater
            unreadCount++
            applyUnreadStyle(pane, index)
        }
    }

    private fun applyUnreadStyle(pane: JTabbedPane, index: Int) {
        pane.setTitleAt(index, "$baseTitle \u25CF")
        pane.setForegroundAt(index, highlightColor)
    }

    private fun clearUnread() {
        val pane = tabbedPane ?: return
        val index = tabIndex
        if (index < 0 || unreadCount == 0) return
        unreadCount = 0
        pane.setTitleAt(index, baseTitle)
        originalForeground?.let { pane.setForegroundAt(index, it) }
    }
}
