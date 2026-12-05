package com.blogspot.cdcsutils.lognote

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit

internal data class FileNameTimeFormat(val regex: String, val datePattern: String) {
    companion object {
        val ANDROID_LOG = FileNameTimeFormat("""^android_log\.\d+\.(\d{14})_\d{14}(?!\d)""", "yyyyMMddHHmmss")
        val LOGNOTE = FileNameTimeFormat("""(?<!\d)\d{8}_\d{2}\.\d{2}\.\d{2}(?!\d)""", "yyyyMMdd_HH.mm.ss")
    }
}

internal class FileNameTimeFilter(format: FileNameTimeFormat) {
    private val regex = Regex(format.regex)
    private val formatter = DateTimeFormatterBuilder()
        .appendPattern(format.datePattern)
        .parseDefaulting(ChronoField.ERA, 1)
        .toFormatter()
        .withResolverStyle(ResolverStyle.STRICT)

    init {
        val sample = LocalDateTime.of(2026, 6, 15, 13, 24, 35)
        LocalDateTime.parse(formatter.format(sample), formatter)
    }

    fun timeFromName(name: String): LocalDateTime? {
        val match = regex.find(name) ?: return null
        val timestamp = if (match.groups.size > 1) match.groups[1]?.value ?: return null else match.value
        return try {
            LocalDateTime.parse(timestamp, formatter)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun findFiles(directory: Path, reference: LocalDateTime, before: Int, after: Int): List<File> {
        val minute = reference.truncatedTo(ChronoUnit.MINUTES)
        val start = minute.minusMinutes(before.toLong())
        val endExclusive = minute.plusMinutes(after.toLong() + 1)
        val files = mutableListOf<File>()
        forEachFileTime(directory) { entry, time ->
            if (time >= start && time < endExclusive && Files.isRegularFile(entry)) {
                files.add(entry.toFile())
            }
        }
        return files
    }

    fun latestFileTime(directory: Path): LocalDateTime? {
        var latest: LocalDateTime? = null
        forEachFileTime(directory) { entry, time ->
            val previous = latest
            if ((previous == null || time > previous) && Files.isRegularFile(entry)) {
                latest = time
            }
        }
        return latest
    }

    private fun forEachFileTime(directory: Path, action: (Path, LocalDateTime) -> Unit) {
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                if (Thread.currentThread().isInterrupted) break
                val time = timeFromName(entry.fileName.toString()) ?: continue
                action(entry, time)
            }
        }
    }
}
