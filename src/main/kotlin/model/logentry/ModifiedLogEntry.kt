package model.logentry

import config.Configs
import config.ExecutorManager
import processor.helper.color.ModifiedEntrySortHelper
import processor.helper.color.ModifiedLoggerResponseHelper

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import javax.swing.table.AbstractTableModel
import kotlin.concurrent.Volatile

/*
 * 记录已被修改的日志模型
 *
 * @author JavelyQAQ
 * @date 2024/10/16
 * @since 1.0.0
 * @see LoggerEntry
 */

class ModifiedLogEntry(private val logEntry: LogEntry) : AbstractTableModel() {
    private val columnNames = listOf("#", "Parameter", "Payload", "Diff", "Status", "Time")
    private val configs = Configs.INSTANCE
    @Volatile
    private var cachedMD5: String? = null

    private var currentRow: Int = -1  // 用于记录table2中选中的row
    private val entryCompletionCounters: ConcurrentHashMap<String, AtomicInteger> = ConcurrentHashMap()

    /**
     * 为一次扫描注册期望完成的请求数。
     * 当所有请求都通过 onTaskCompleted() 回报完成后触发最终分析；
     * 若存在超时/异常导致未回报，也会在 scanTimeout 后兜底结束，避免 Flag 永久停留在 Scanning。
     */
    fun addExpectedEntriesForMD5(md5: String, count: Int) {
        if (count <= 0) {
            finalizeScan(md5)
            return
        }
        val counter = AtomicInteger(count)
        entryCompletionCounters[md5] = counter
        val timeout = configs.scanTimeout.coerceAtLeast(1000L)
        try {
            ExecutorManager.get().executorService.schedule({
                if (entryCompletionCounters.remove(md5, counter)) {
                    finalizeScan(md5)
                }
            }, timeout, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            println("Failed to schedule scan timeout for MD5 $md5: ${e.message}")
        }
    }

    /**
     * 每个 FUZZ 请求结束时调用一次（无论成功、失败或超时）
     */
    fun onTaskCompleted(md5: String) {
        val counter = entryCompletionCounters[md5] ?: return
        synchronized(counter) {
            if (entryCompletionCounters[md5] !== counter) return
            val remaining = counter.decrementAndGet()
            if (remaining <= 0 && entryCompletionCounters.remove(md5, counter)) {
                try {
                    ExecutorManager.get().executorService.submit { finalizeScan(md5) }
                } catch (e: Exception) {
                    finalizeScan(md5)
                }
            }
        }
    }

    /**
     * 所有payload执行完毕或超时后的检查操作
     */
    private fun finalizeScan(md5: String): Boolean {
        logEntry.setIsChecked(md5, true)
        val logs = logEntry.getEntry(md5) ?: return false

        try {
            ModifiedLoggerResponseHelper.processEntries(logs)
            val checkInteresting = ModifiedLoggerResponseHelper.checkInteresting(logs)
            logEntry.notifyFlagUpdated(md5)
            println("All entries for MD5 $md5 have been added. is checkInteresting ? =$checkInteresting, entries=${logs.modifiedEntries.size}")
        } catch (e: Exception) {
            println("Finalize scan failed for MD5 $md5: ${e.message}")
        }
        return true
    }

    override fun getRowCount(): Int {
        return cachedMD5?.let { md5 ->
            logEntry.getEntry(md5)?.modifiedEntries?.size ?: 0
        } ?: 0
    }

    override fun getColumnCount(): Int = columnNames.size

    override fun getColumnName(column: Int): String = columnNames[column]

    override fun getValueAt(rowIndex: Int, columnIndex: Int): Any {
        val md5 = cachedMD5 ?: return ""
        val entry = logEntry.getEntry(md5) ?: return ""
        val entries = entry.modifiedEntries

        return synchronized(entries) { // 确保线程安全
            if (rowIndex < 0 || rowIndex >= entries.size) return ""
            val modifiedEntry = entries[rowIndex]
            when (columnNames[columnIndex]) {
                "#" -> rowIndex + 1  // 1-based like main table
                "Parameter" -> modifiedEntry.parameter
                "Payload" -> modifiedEntry.payload
                "Diff" -> modifiedEntry.diff
                "Status" -> modifiedEntry.status.toInt()
                "Time" -> modifiedEntry.time
                else -> ""
            }
        }
    }

    fun setCurrentEntry(md5: String?) {
        if (cachedMD5 != md5) {
            cachedMD5 = md5
            currentRow = -1
            fireTableDataChanged()
        }
    }

    fun clearSelection() {
        if (cachedMD5 != null || currentRow != -1) {
            cachedMD5 = null
            currentRow = -1
            fireTableDataChanged()
        }
    }

    fun removeEntry(md5: String) {
        entryCompletionCounters.remove(md5)
        if (cachedMD5 == md5) {
            clearSelection()
        }
    }

    fun setCurrentRowIndex(index: Int) {
        currentRow = index
    }

    fun getModifiedEntry(md5: String?, index: Int): ModifiedLogDataModel? {
        if (md5 == null) return null
        val entries = logEntry.getEntry(md5)?.modifiedEntries?.toList()
        return entries?.getOrNull(index)
    }

    fun addModifiedEntry(md5: String, modifiedEntry: ModifiedLogDataModel, diffString: String?) {
        val logEntryModel = logEntry.getEntry(md5) ?: return
        val entries = logEntryModel.modifiedEntries
        modifiedEntry.diffString = diffString

        synchronized(entries) {
            entries.add(modifiedEntry)
            val newIndex = entries.size - 1

            // 双重验证：确保索引在模型范围内
            if (newIndex >= 0 && newIndex < rowCount) {
                SwingUtilities.invokeLater {
                    fireTableRowsInserted(newIndex, newIndex)
                }
            }
        }

        // 若扫描已因超时提前结束，后到的响应也需要重新计算颜色，避免无颜色展示
        if (!entryCompletionCounters.containsKey(md5)) {
            try {
                ModifiedLoggerResponseHelper.processEntries(logEntryModel)
                ModifiedLoggerResponseHelper.checkInteresting(logEntryModel)
                logEntry.notifyFlagUpdated(md5)
                SwingUtilities.invokeLater { fireTableDataChanged() }
            } catch (e: Exception) {
                println("Color late entry failed for MD5 $md5: ${e.message}")
            }
        }
    }

    /**
     *  对日志列表进行颜色排序
     */
    fun sortByColor() {
        this.cachedMD5?.let { md5 ->
            logEntry.getEntry(md5)?.let { entry ->
                SwingUtilities.invokeLater {
                    synchronized(entry.modifiedEntries) {
                        ModifiedEntrySortHelper.sortByColor(entry.modifiedEntries)
                    }
                    fireTableDataChanged()
                }
            }
        }
    }

    fun clear() {
        this.cachedMD5 = null
        entryCompletionCounters.clear()
        fireTableDataChanged()
    }

    fun getCurrentMD5(): String? = cachedMD5
    fun getCurrentRow(): Int = currentRow
}
