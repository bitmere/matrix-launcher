package com.matrix.launcher

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.UUID

/** App-owned storage only. Call on IO; constructor does no filesystem work. */
internal class MatrixBackupFiles(private val external: File?, private val internal: File) {
    companion object { const val MAX_FILES = 32 }

    data class Cursor(val file: File, val modified: FileTime)
    data class Listing(val files: List<File>, val storageUnavailable: Boolean, val next: Cursor? = null)

    private fun roots(): List<File> =
        listOfNotNull(external?.let { File(it, "backups") }, File(internal, "backups")).distinct()

    fun save(json: String, write: (File, ByteArray) -> Unit = { file, bytes ->
        file.outputStream().use { it.write(bytes); it.fd.sync() }
    }): File {
        val bytes = backupBytes(json)
        MatrixBackup.decode(json).getOrThrow()
        val directory = roots().firstOrNull {
            (Files.isDirectory(it.toPath(), LinkOption.NOFOLLOW_LINKS) || it.mkdirs()) &&
                Files.isDirectory(it.toPath(), LinkOption.NOFOLLOW_LINKS)
        }
            ?: throw IOException("Cannot create backup directory")
        val target = File(directory, uniqueBackupName())
        val staged = File.createTempFile("matrix-backup-", ".tmp", directory)
        try {
            write(staged, bytes)
            if (!staged.renameTo(target)) throw IOException("Cannot finish backup")
            pruneOverflow(directory, target)
            return target.absoluteFile
        } finally { staged.delete() }
    }

    private fun pruneOverflow(directory: File, keep: File) {
        val entries = directory.listFiles { file -> file.isFile && file.extension == "json" }
            ?.sortedByDescending { it.lastModified() } ?: return
        if (entries.size <= MAX_FILES) return
        val keepPath = keep.absolutePath
        for (stale in entries.drop(MAX_FILES)) {
            if (stale.absolutePath != keepPath) stale.delete()
        }
    }

    /** Bound retained entries while iterating; never allocate the entire directory listing. */
    fun list(after: Cursor? = null, checkActive: () -> Unit = {}): Listing {
        val order = compareByDescending<Cursor> { it.modified }.thenBy { it.file.absolutePath }
        val files = java.util.TreeSet(order)
        var storageUnavailable = false
        for (root in roots()) {
            val path = root.toPath()
            try {
                if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) continue
                if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw IOException("Backup directory is unavailable")
                Files.newDirectoryStream(path, "*.json").use { entries ->
                    for (entry in entries) {
                        checkActive()
                        val attrs = try {
                            Files.readAttributes(entry, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                        } catch (_: NoSuchFileException) { continue }
                        if (!attrs.isRegularFile) continue
                        val candidate = Cursor(entry.toFile().absoluteFile, attrs.lastModifiedTime())
                        if (after != null && order.compare(candidate, after) <= 0) continue
                        files.add(candidate)
                        if (files.size > MAX_FILES + 1) files.pollLast()
                    }
                }
            } catch (_: IOException) {
                storageUnavailable = true
            } catch (_: SecurityException) {
                storageUnavailable = true
            } catch (_: java.nio.file.DirectoryIteratorException) {
                storageUnavailable = true
            }
        }
        val hasMore = files.size > MAX_FILES
        if (hasMore) files.pollLast()
        return Listing(files.map { it.file }, storageUnavailable, if (hasMore) files.last() else null)
    }

    fun read(file: File): MatrixBackupData {
        val path = file.absoluteFile.toPath()
        require(file.extension == "json" && roots().any {
            val root = it.absoluteFile.toPath()
            path.parent == root && Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
        }) {
            "Not a local backup"
        }
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { "Backup is unavailable" }
        return Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use {
            MatrixBackup.decode(BoundedInput.readText(it, MatrixBackup.MAX_BYTES)).getOrThrow()
        }
    }

    fun copyLatestTo(publish: (String, ByteArray) -> String): String? {
        val listing = list()
        val file = listing.files.firstOrNull() ?: return if (listing.storageUnavailable) {
            throw IOException("Backup storage is unavailable")
        } else null
        val data = read(file)
        // Filter secrets again before moving a user-editable local file into shared storage.
        return publish(uniqueBackupName(), backupBytes(MatrixBackup.encode(data.prefs, data.themeJson)))
    }
}

internal class BackupSizeException : IOException("Backup exceeds size limit")

internal fun backupBytes(json: String): ByteArray = json.toByteArray(Charsets.UTF_8).also {
    if (it.size > MatrixBackup.MAX_BYTES) throw BackupSizeException()
}

private fun uniqueBackupName(): String = MatrixBackup.defaultFileName().removeSuffix(".json") +
    "-" + UUID.randomUUID() + ".json"

/** Publish only after the complete copy has been written. Preserve the original failure if cleanup fails. */
internal inline fun <T> publishPendingBackup(
    entry: T, write: (T) -> Unit, publish: (T) -> Unit, remove: (T) -> Unit
) {
    try {
        write(entry)
        publish(entry)
    } catch (failure: Exception) {
        runCatching { remove(entry) }
        throw failure
    }
}
