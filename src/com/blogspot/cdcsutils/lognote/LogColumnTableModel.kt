package com.blogspot.cdcsutils.lognote

import java.util.regex.Pattern

data class LogColumnItem(val mName: String, val mNth: Int, val mWidth: Int) {
    fun toDefinition(): String = "$mName,$mNth,$mWidth"

    companion object {
        const val LINE_POSITION = -1
        const val PROCESS_POSITION = -2

        fun parse(entry: String, tokenCount: Int): LogColumnItem? {
            val fields = entry.split(",").map(String::trim)
            if (fields.size != 3 || fields[0].isBlank()) return null
            val position = fields[1].toIntOrNull() ?: return null
            val width = fields[2].toIntOrNull() ?: return null
            if (position !in PROCESS_POSITION until tokenCount || width < -1) return null
            return LogColumnItem(fields[0], position, width)
        }

        fun defaultCompactColumns(definition: String, tokenCount: Int, logPosition: Int): String {
            val columns = definition.split("|").mapNotNull { parse(it, tokenCount) }
                .filter { it.mNth >= 0 && (it.mNth == logPosition || it.mName.equals("Time", ignoreCase = true)) }
                .toMutableList()
            if (columns.none { it.mNth == logPosition }) {
                columns.add(LogColumnItem("Log", logPosition, -1))
            }
            columns.add(0, LogColumnItem("Line", LINE_POSITION, LogTable.COLUMN_0_WIDTH))
            return columns.joinToString("|", transform = LogColumnItem::toDefinition)
        }
    }
}

class LogColumnTableModel(mainUI: MainUI, baseModel: LogTableModel?) : LogTableModel(mainUI, baseModel) {

    private val mColumnFormat = FormatManager.getInstance().mCurrFormat
    private val mLogNth = mColumnFormat.mLogPosition
    private val mRegularItems = buildList {
        add(LogColumnItem("Line", LogColumnItem.LINE_POSITION, 0))
        add(LogColumnItem("Process", LogColumnItem.PROCESS_POSITION, 0))
        addAll(parseColumns(mColumnFormat.mColumnNames).filter { it.mNth >= 0 })
        if (none { it.mNth == mLogNth }) {
            add(LogColumnItem("Log", mLogNth, -1))
        }
    }
    private val mCompactItems = parseColumns(mColumnFormat.mCompactColumnNames).ifEmpty {
        parseColumns(LogColumnItem.defaultCompactColumns(mColumnFormat.mColumnNames, mTokenCount, mLogNth))
    }
    internal val mRegularColumnCount = mRegularItems.size
    val mColumnItems = mRegularItems + mCompactItems
    internal val mLogColumnIndex = mRegularItems.indexOfFirst { it.mNth == mLogNth }

    private fun parseColumns(definition: String): List<LogColumnItem> =
        definition.split("|").mapNotNull { LogColumnItem.parse(it, mTokenCount) }

    override fun isLineColumn(column: Int): Boolean =
        column >= 0 && mColumnItems[column].mNth == LogColumnItem.LINE_POSITION

    override fun isProcessColumn(column: Int): Boolean =
        column >= 0 && mColumnItems[column].mNth == LogColumnItem.PROCESS_POSITION

    override fun getColumnName(column: Int): String {
        return mColumnItems[column].mName
    }

    override fun getColumnCount(): Int {
        return mColumnItems.size
    }

    override fun getValueAt(rowIndex: Int, columnIndex: Int): Any {
        try {
            if (rowIndex >= 0 && mLogItems.size > rowIndex) {
                val logItem = mLogItems[rowIndex]
                if (isLineColumn(columnIndex)) {
                    return logItem.mNum.toString() + " "
                } else if (isProcessColumn(columnIndex)) {
                    if (TypeShowProcessName != SHOW_PROCESS_NONE) {
                        if (logItem.mProcessName == null) {
                            if (mSortedPidTokIdx >= 0 && logItem.mTokenFilterLogs.size > mSortedPidTokIdx) {
                                return if (logItem.mTokenFilterLogs[mSortedPidTokIdx] == "0") {
                                    "0"
                                } else {
                                    ProcessList.getInstance().getProcessName(logItem.mTokenFilterLogs[mSortedPidTokIdx])
                                        ?: ""
                                }
                            }
                        } else {
                            return logItem.mProcessName
                        }
                    }
                    else {
                        return ""
                    }
                } else {
                    logItem.mTokenLogs?.let {
                        val tokenIdx = mColumnItems[columnIndex].mNth
                        if (tokenIdx in it.indices) {
                            return it[tokenIdx]
                        }
                    }

                    if (logItem.mTokenLogs == null && mColumnItems[columnIndex].mNth == mLogNth) {
                        return logItem.mLogLine
                    }
                }
            }
        } catch (e:ArrayIndexOutOfBoundsException) {
            e.printStackTrace()
        }

        return if (columnIndex == COLUMN_NUM) {
            -1
        } else {
            ""
        }
    }

    override fun makeLogItem(num: Int, logLine: String, prevLevel: Int): LogItem {
        return makeLogItemFromSplit(num, logLine, prevLevel, FormatManager.splitLog(logLine, mTokenCount, mSeparator, mSeparatorList))
    }

    override fun resolveContinuationLevel(logLine: String, prevLevel: Int): Int =
        if (logLine.isEmpty()) LEVEL_NONE else prevLevel

    override fun makeLogItemFromSplit(num: Int, logLine: String, prevLevel: Int, textSplited: List<String>): LogItem {
        val level: Int
        val tokenFilterLogs: Array<String>
        val tokenLogs: List<String>?
        val log: String
        val isNormal: Boolean

        if (textSplited.size == mTokenCount) {
            isNormal = true
            level = if (mLevelIdx >= 0) {
                mLevelMap[textSplited[mLevelIdx]] ?: LEVEL_NONE
            } else {
                LEVEL_NONE
            }
            tokenFilterLogs = Array(mSortedTokenFilters.size) {
                if (mSortedTokenFilters[it].mPosition >= 0) {
                    FormatManager.internToken(textSplited[mSortedTokenFilters[it].mPosition])
                } else {
                    ""
                }
            }
            log = textSplited[mLogNth]
            tokenLogs = textSplited
        } else {
            // continuation line : inherit the level of the previous log line, but keep blank lines unleveled
            isNormal = false
            level = if (logLine.isEmpty()) {
                LEVEL_NONE
            } else {
                prevLevel
            }
            tokenFilterLogs = mEmptyTokenFilters
            log = logLine
            tokenLogs = null
        }

        val processName = if (TypeShowProcessName != SHOW_PROCESS_NONE && mSortedPidTokIdx >= 0 && tokenFilterLogs.size > mSortedPidTokIdx) {
            ProcessList.getInstance().getProcessName(tokenFilterLogs[mSortedPidTokIdx])
        } else {
            null
        }

        return LogItem(num, log, level, tokenFilterLogs, tokenLogs, processName, isNormal)
    }

    override fun getPatternPrintFilter(col: Int): Pattern? {
        var pattern: Pattern? = null
        if (mColumnItems[col].mNth == mLogNth) {
            pattern = mPatternPrintFilter
        }
        else {
            val tokenNth = mColumnItems[col].mNth
            for (idx in 0 until FormatManager.MAX_TOKEN_FILTER_COUNT) {
                if (tokenNth == mTokenFilters[idx].mPosition) {
                    pattern = mPatternShowTokens[idx]
                    break
                }
            }
        }

        return pattern
    }
}
