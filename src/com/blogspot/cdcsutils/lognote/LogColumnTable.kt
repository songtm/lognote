package com.blogspot.cdcsutils.lognote

import javax.swing.table.DefaultTableColumnModel
import javax.swing.table.TableColumn
import javax.swing.table.TableColumnModel

class LogColumnTable(private val tableModel: LogColumnTableModel) : LogTable(tableModel) {
    private val mRegularColumns = columnModel
    private val mCompactColumns = DefaultTableColumnModel()
    private var mPreferredLogWidth = 0
    private val mColumnItems = tableModel.mColumnItems
    private var mIsNeedUpdateColumnWidth = true

    init {
        val cellRenderer = LogCellRenderer()
        for (index in LogTableModel.COLUMN_LOG_START until tableModel.mRegularColumnCount) {
            mRegularColumns.getColumn(index).cellRenderer = cellRenderer
        }
        for (index in tableModel.mRegularColumnCount until mColumnItems.size) {
            val column = mRegularColumns.getColumn(tableModel.mRegularColumnCount)
            column.cellRenderer = when {
                tableModel.isLineColumn(index) -> mRegularColumns.getColumn(LogTableModel.COLUMN_NUM).cellRenderer
                tableModel.isProcessColumn(index) -> mRegularColumns.getColumn(LogTableModel.COLUMN_PROCESS_NAME).cellRenderer
                else -> cellRenderer
            }
            val width = mColumnItems[index].mWidth
            if (width >= 0) column.preferredWidth = width
            mRegularColumns.removeColumn(column)
            mCompactColumns.addColumn(column)
        }
        updateProcessNameColumnWidth(false)
    }

    fun setCompactMode(enabled: Boolean) {
        val columns = if (enabled) mCompactColumns else mRegularColumns
        // Use JTable's setter to update the header and invalidate the table layout.
        setColumnModel(columns)
    }

    override fun copyColumnModel(): TableColumnModel = mRegularColumns

    override fun updateProcessNameColumnWidth(isShow: Boolean) {
        setProcessNameColumnWidth(mRegularColumns, isShow)
        setProcessNameColumnWidth(mCompactColumns, isShow)
        if (isShow) {
            for (index in 0 until mCompactColumns.columnCount) {
                val column = mCompactColumns.getColumn(index)
                val width = mColumnItems[column.modelIndex].mWidth
                if (tableModel.isProcessColumn(column.modelIndex) && width >= 0) {
                    column.preferredWidth = width
                }
            }
        }
        mIsNeedUpdateColumnWidth = true
    }

    override fun updateColumnWidth(width: Int, scrollVBarWidth: Int) {
        if (mIsMousePressedTableHeader) {
            return
        }

        val chromeWidth = VStatusPanel.VIEW_RECT_WIDTH + scrollVBarWidth + 2
        if (columnModel !== mRegularColumns) {
            var remainingWidth = width - chromeWidth
            var flexibleColumn: TableColumn? = null
            for (viewIndex in 0 until columnCount) {
                val column = columnModel.getColumn(viewIndex)
                if (column.maxWidth > 0 && mColumnItems[column.modelIndex].mWidth == -1) {
                    flexibleColumn?.let { remainingWidth -= it.preferredWidth }
                    flexibleColumn = column
                } else {
                    remainingWidth -= column.preferredWidth
                }
            }
            flexibleColumn?.let { it.preferredWidth = remainingWidth.coerceAtLeast(it.minWidth) }
            return
        }

        val numberWidth = getNumColumnWidth(getFontMetrics(font))
        val process = columnModel.getColumn(convertColumnIndexToView(LogTableModel.COLUMN_PROCESS_NAME))
        val preferredLogWidth = maxOf(width, LogWidth) - numberWidth - chromeWidth - process.width
        val number = columnModel.getColumn(convertColumnIndexToView(LogTableModel.COLUMN_NUM))
        if (number.preferredWidth != numberWidth || mPreferredLogWidth != preferredLogWidth || mIsNeedUpdateColumnWidth) {
            number.preferredWidth = numberWidth
            if (mIsNeedUpdateColumnWidth) {
                var remainWidth = preferredLogWidth
                var flexibleColumn: TableColumn? = null
                for (index in LogTableModel.COLUMN_LOG_START until tableModel.mRegularColumnCount) {
                    val column = columnModel.getColumn(convertColumnIndexToView(index))
                    val configuredWidth = mColumnItems[index].mWidth
                    if (configuredWidth == -1) {
                        flexibleColumn = column
                    } else {
                        column.preferredWidth = configuredWidth
                        remainWidth -= configuredWidth
                    }
                }
                if (remainWidth > 0) {
                    flexibleColumn?.preferredWidth = remainWidth
                }
                mIsNeedUpdateColumnWidth = false
            }
            mPreferredLogWidth = preferredLogWidth
        }
    }

    override fun getLogText(row: Int): String {
        return tableModel.getValueAt(row, tableModel.mLogColumnIndex).toString()
    }
}
