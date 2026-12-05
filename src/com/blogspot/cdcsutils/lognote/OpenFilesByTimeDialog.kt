package com.blogspot.cdcsutils.lognote

import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.FileDialog
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.io.File
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.concurrent.ExecutionException
import java.util.regex.PatternSyntaxException
import javax.swing.*
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

internal class OpenFilesByTimeDialog(
    owner: JFrame,
    initialDirectory: File?,
    private val config: ConfigManager,
) : JDialog(owner, Strings.OPEN_FILES_BY_TIME, true) {
    private data class Preset(val name: String, val format: FileNameTimeFormat, val builtIn: Boolean = false) {
        override fun toString() = name
    }

    private val builtInPresets = listOf(
        Preset(Strings.FILE_TIME_ANDROID_LOG, FileNameTimeFormat.ANDROID_LOG, builtIn = true),
        Preset(Strings.FILE_TIME_LOGNOTE, FileNameTimeFormat.LOGNOTE, builtIn = true),
    )

    private val referenceFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
        .withResolverStyle(ResolverStyle.STRICT)
    private val directory = JTextField(initialDirectory?.path ?: File("").absolutePath, 32)
    private val browse = JButton(Strings.BROWSE)
    private val presets = JComboBox<Preset>()
    private val save = JButton(Strings.SAVE_FILE_TIME_FORMAT)
    private val regex = JTextField(32)
    private val datePattern = JTextField(32)
    private val reference = JTextField(LocalDateTime.now().format(referenceFormatter), 16)
    private val before = JTextField("5", 6)
    private val after = JTextField("5", 6)
    private val status = JLabel(" ")
    private val open = JButton(Strings.OPEN)
    private val scanControls = listOf<JComponent>(directory, browse, presets, save, regex, datePattern, reference, before, after, open)
    private var worker: SwingWorker<List<File>, Void>? = null
    private var referenceFile: File? = null
    private var referenceWorker: SwingWorker<LocalDateTime?, Void>? = null
    private val referenceUpdateTimer = Timer(250) { updateReferenceFromNames() }.apply { isRepeats = false }

    var selectedFiles: List<File> = emptyList()
        private set

    init {
        defaultCloseOperation = DISPOSE_ON_CLOSE
        val form = JPanel(GridBagLayout())
        var rowIndex = 0
        fun row(label: String, field: JComponent, button: JButton? = null) {
            form.add(JLabel(label).apply { labelFor = field }, GridBagConstraints().apply {
                gridx = 0
                gridy = rowIndex
                anchor = GridBagConstraints.LINE_START
                insets = Insets(4, 0, 4, 10)
            })
            form.add(field, GridBagConstraints().apply {
                gridx = 1
                gridy = rowIndex
                gridwidth = if (button == null) 2 else 1
                weightx = 1.0
                fill = GridBagConstraints.HORIZONTAL
                insets = Insets(4, 0, 4, 0)
            })
            if (button != null) {
                form.add(button, GridBagConstraints().apply {
                    gridx = 2
                    gridy = rowIndex
                    insets = Insets(4, 8, 4, 0)
                })
            }
            rowIndex++
        }
        row(Strings.FILE_TIME_DIRECTORY, directory, browse)
        row(Strings.FILE_TIME_PRESET, presets, save)
        row(Strings.FILE_TIME_REGEX, regex)
        row(Strings.FILE_TIME_PATTERN, datePattern)
        row(Strings.FILE_TIME_REFERENCE, reference)
        row(Strings.FILE_TIME_BEFORE, before)
        row(Strings.FILE_TIME_AFTER, after)
        regex.toolTipText = Strings.FILE_TIME_REGEX_HELP
        datePattern.toolTipText = Strings.FILE_TIME_PATTERN_HELP
        browse.toolTipText = Strings.FILE_TIME_BROWSE_PROMPT

        presets.addActionListener {
            val preset = presets.selectedItem as? Preset ?: return@addActionListener
            regex.text = preset.format.regex
            datePattern.text = preset.format.datePattern
        }
        loadPresets()
        directory.onTextChanged {
            referenceFile = null
            scheduleReferenceUpdate()
        }
        regex.onTextChanged { scheduleReferenceUpdate() }
        datePattern.onTextChanged { scheduleReferenceUpdate() }
        reference.onTextChanged { cancelReferenceUpdate() }
        browse.addActionListener { chooseDirectory() }
        save.addActionListener { savePreset() }
        open.addActionListener { search() }
        val cancel = JButton(Strings.CANCEL).apply { addActionListener { dispose() } }
        val buttons = JPanel().apply {
            add(open)
            add(cancel)
        }
        val footer = JPanel(BorderLayout()).apply {
            add(status, BorderLayout.CENTER)
            add(buttons, BorderLayout.LINE_END)
        }
        contentPane = JPanel(BorderLayout(0, 8)).apply {
            border = BorderFactory.createEmptyBorder(12, 12, 8, 12)
            add(form, BorderLayout.CENTER)
            add(footer, BorderLayout.SOUTH)
        }
        rootPane.defaultButton = open
        pack()
        minimumSize = size
        setLocationRelativeTo(owner)
    }

    private fun chooseDirectory() {
        val picker = FileDialog(this, Strings.FILE_TIME_BROWSE_PROMPT, FileDialog.LOAD)
        try {
            picker.directory = File(directory.text.trim()).absolutePath
            picker.isVisible = true
            val file = picker.files.firstOrNull() ?: return
            val parent = file.absoluteFile.parentFile ?: return
            directory.text = parent.path
            referenceFile = file
            scheduleReferenceUpdate()
        } finally {
            picker.dispose()
        }
    }

    private fun JTextField.onTextChanged(action: () -> Unit) {
        document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(event: DocumentEvent) = action()
            override fun removeUpdate(event: DocumentEvent) = action()
            override fun changedUpdate(event: DocumentEvent) = action()
        })
    }

    private fun scheduleReferenceUpdate() {
        cancelReferenceUpdate()
        referenceUpdateTimer.start()
    }

    private fun cancelReferenceUpdate() {
        referenceUpdateTimer.stop()
        val previous = referenceWorker
        referenceWorker = null
        previous?.cancel(true)
    }

    private fun updateReferenceFromNames() {
        val path = directory.text.trim()
        if (path.isEmpty() || regex.text.isBlank()) return
        val file = referenceFile
        val format = FileNameTimeFormat(regex.text, datePattern.text)
        referenceWorker = object : SwingWorker<LocalDateTime?, Void>() {
            override fun doInBackground(): LocalDateTime? {
                val filter = FileNameTimeFilter(format)
                return if (file != null) filter.timeFromName(file.name) else filter.latestFileTime(File(path).toPath())
            }

            override fun done() {
                if (referenceWorker !== this) return
                referenceWorker = null
                val time = try {
                    get()
                } catch (_: ExecutionException) {
                    // The directory or format may be incomplete while the user is editing it.
                    null
                }
                time?.let { reference.text = it.format(referenceFormatter) }
            }
        }.also { it.execute() }
    }

    private fun loadPresets(selected: Preset = builtInPresets.first()) {
        val items = builtInPresets +
            config.loadFileTimeFormats().map { (name, format) -> Preset(name, format) }
        presets.model = DefaultComboBoxModel(items.toTypedArray())
        presets.selectedItem = selected
    }

    private fun savePreset() {
        val format = FileNameTimeFormat(regex.text, datePattern.text)
        if (validateFormat(format) == null) return
        val selected = presets.selectedItem as? Preset
        val suggestedName = selected?.takeUnless { it.builtIn }?.name.orEmpty()
        val name = JOptionPane.showInputDialog(this, Strings.NAME, suggestedName)?.trim() ?: return
        val existing = config.loadFileTimeFormats()[name]
        if (name.isBlank() || (existing == null && builtInPresets.any { it.name == name })) {
            showError(Strings.FILE_TIME_INVALID_NAME)
            return
        }
        if (existing != null && existing != format &&
            JOptionPane.showConfirmDialog(
                this, Strings.FILE_TIME_REPLACE, title, JOptionPane.YES_NO_OPTION,
            ) != JOptionPane.YES_OPTION
        ) return
        if (config.saveFileTimeFormat(name, format)) {
            loadPresets(Preset(name, format))
            status.text = Strings.FILE_TIME_SAVED
        } else {
            showError(Strings.FILE_TIME_SAVE_FAILED)
        }
    }

    private fun validateFormat(format: FileNameTimeFormat): FileNameTimeFilter? {
        if (format.regex.isBlank()) {
            showError(Strings.FILE_TIME_REGEX_HELP)
            return null
        }
        return try {
            FileNameTimeFilter(format)
        } catch (e: PatternSyntaxException) {
            showError("${Strings.FILE_TIME_REGEX} — ${e.description}")
            null
        } catch (_: IllegalArgumentException) {
            showError(Strings.FILE_TIME_PATTERN_HELP)
            null
        } catch (_: DateTimeException) {
            showError(Strings.FILE_TIME_PATTERN_HELP)
            null
        }
    }

    private fun search() {
        val path = directory.text.trim()
        if (path.isEmpty()) {
            showError(Strings.FILE_TIME_DIRECTORY_ERROR)
            return
        }
        val referenceTime = try {
            LocalDateTime.parse(reference.text.trim(), referenceFormatter)
        } catch (_: DateTimeException) {
            showError(Strings.FILE_TIME_INVALID_REFERENCE)
            return
        }
        val minutesBefore = before.text.trim().toIntOrNull()
        val minutesAfter = after.text.trim().toIntOrNull()
        if (minutesBefore == null || minutesBefore < 0 || minutesAfter == null || minutesAfter < 0) {
            showError(Strings.FILE_TIME_INVALID_MINUTES)
            return
        }
        val filter = validateFormat(FileNameTimeFormat(regex.text, datePattern.text)) ?: return

        cancelReferenceUpdate()
        scanControls.forEach { it.isEnabled = false }
        cursor = Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR)
        status.text = Strings.FILE_TIME_SEARCHING
        worker = object : SwingWorker<List<File>, Void>() {
            override fun doInBackground() = filter.findFiles(File(path).toPath(), referenceTime, minutesBefore, minutesAfter)

            override fun done() {
                if (isCancelled) return
                worker = null
                scanControls.forEach { it.isEnabled = true }
                cursor = Cursor.getDefaultCursor()
                status.text = " "
                val files = try {
                    get()
                } catch (e: ExecutionException) {
                    showError("${Strings.FILE_TIME_DIRECTORY_ERROR}\n${e.cause?.localizedMessage ?: path}")
                    return
                }
                if (files.isEmpty()) {
                    status.text = Strings.FILE_TIME_NO_MATCHES
                } else {
                    selectedFiles = files
                    dispose()
                }
            }
        }.also { it.execute() }
    }

    private fun showError(message: String) {
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.ERROR_MESSAGE)
    }

    override fun dispose() {
        cancelReferenceUpdate()
        worker?.cancel(true)
        super.dispose()
    }
}
