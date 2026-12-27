package model.logentry

import burp.api.montoya.MontoyaApi
import burp.api.montoya.http.message.HttpRequestResponse
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import javax.swing.table.AbstractTableModel

/*
 * 日志表格
 * @author JaveleyQAQ
 * @since 2024/10/16
 * @version 1.0
 * @see LogEntry
 */



class LogEntry(val api: MontoyaApi) : AbstractTableModel() {
    companion object {
        const val FLAG_SQL_ERROR = "SQL Error"
        const val FLAG_INTERESTING = "Interesting"
        const val FLAG_SCANNING = "Scanning"
        const val FLAG_MAX_PARAMS = "Max Params"
        const val FLAG_SKIP_URL = "Skip URL"
        const val FLAG_CLEAN = "Clean"
    }

    private val entries = CopyOnWriteArrayList<LogEntryModel>()
    private val md5ToEntry = ConcurrentHashMap<String, LogEntryModel>()
    private val nextId = AtomicInteger(0)
    private val columnNames = listOf("#", "Method", "Host", "Path", "Status", "Length", "MIME", "Flag")

    override fun getRowCount(): Int = entries.size
    override fun getColumnCount(): Int = columnNames.size
    override fun getColumnName(column: Int): String = columnNames[column]

    override fun getColumnClass(columnIndex: Int): Class<*> = when (columnNames[columnIndex]) {
        "#", "Status", "Length" -> Int::class.javaObjectType
        else -> String::class.java
    }

    @Synchronized
    private fun addEntry(
        parametersMD5: String,
        requestResponse: HttpRequestResponse,
        comments: String? = null
    ): Int {
        if (md5ToEntry.containsKey(parametersMD5)) return -1

        val newId = nextId.getAndIncrement()
        val entry = LogEntryModel(
            id = newId,
            requestResponse = requestResponse,
            parametersMD5 = parametersMD5,
            isChecked = false,
            comments = comments
        )

        md5ToEntry[parametersMD5] = entry
        entries.add(entry)

        // 关键，在添加元素后立即获取索引，避免竞争条件导致 index out range
        val currentRowCount = entries.size
        val rowIndex = currentRowCount - 1

        SwingUtilities.invokeLater {
            if (rowIndex in 0 until entries.size) {
                fireTableRowsInserted(rowIndex, rowIndex)
            }
        }
        return newId
    }

    fun add(parametersMD5: String, requestResponse: HttpRequestResponse): Int =
        addEntry(parametersMD5, requestResponse)

    fun markRequestWithExcessiveParameters(requestHash: String, requestResponse: HttpRequestResponse): Int =
        addEntry(requestHash, requestResponse, "Excessive Parameters")

    fun markRequestWithSkipRegexURL(requestHash: String, requestResponse: HttpRequestResponse): Int =
        addEntry(requestHash, requestResponse, "Matching Skip Regex URL")

    @Synchronized
    override fun getValueAt(rowIndex: Int, columnIndex: Int): Any {
        if (rowIndex !in 0 until rowCount) return ""
        val entry = entries[rowIndex]
        return when (columnNames[columnIndex]) {
            "#" -> entry.id + 1
            "Method" -> entry.method
            "Host" -> entry.host
            "Path" -> entry.path
            "Status" -> entry.status.toInt()
            "Length" -> entry.bodyLength
            "MIME" -> entry.mimeType
            "Flag" -> getFlagDisplay(entry)
            else -> ""
        }
    }

    fun getFlagDisplay(entry: LogEntryModel): String = when {
        entry.hasVulnerability -> FLAG_SQL_ERROR
        entry.interesting -> FLAG_INTERESTING
        entry.comments == "Excessive Parameters" -> FLAG_MAX_PARAMS
        entry.comments == "Matching Skip Regex URL" -> FLAG_SKIP_URL
        entry.isChecked -> FLAG_CLEAN
        else -> FLAG_SCANNING
    }

    @Synchronized
    fun setVulnerability(parametersMD5: String, hasVulnerability: Boolean) {
        md5ToEntry[parametersMD5]?.let { entry ->
            entry.hasVulnerability = hasVulnerability
            notifyFlagUpdated(parametersMD5)
        }
    }

    fun setIsChecked(parametersMD5: String, isChecked: Boolean) {
        md5ToEntry[parametersMD5]?.let { entry ->
            entry.isChecked = isChecked
            notifyFlagUpdated(parametersMD5)
        }
    }

    fun notifyFlagUpdated(parametersMD5: String) {
        md5ToEntry[parametersMD5]?.let { entry ->
            val rowIndex = entries.indexOf(entry)
            if (rowIndex >= 0) {
                val flagCol = columnNames.indexOf("Flag")
                SwingUtilities.invokeLater {
                    if (rowIndex < entries.size) {
                        fireTableCellUpdated(rowIndex, flagCol)
                    }
                }
            }
        }
    }

    fun getEntry(parametersMD5: String): LogEntryModel? = md5ToEntry[parametersMD5]

    fun getEntryByIndex(index: Int): LogEntryModel? = entries.getOrNull(index)

    fun getAllEntriesSnapshot(): List<LogEntryModel> = entries.toList()

    fun clear() {
        entries.clear()
        md5ToEntry.clear()
        nextId.set(0)
        fireTableDataChanged()
    }
    fun getEntryMD5ByIndex(index: Int): String? = entries.getOrNull(index)?.parametersMD5

    fun deleteSelectedItem(index: Int): Boolean{
        val parametersMD5 = getEntryMD5ByIndex(index)?: return false
        md5ToEntry.remove(parametersMD5)
        entries.removeAt(index)
        fireTableRowsDeleted(index, index)
        return true
    }
}