package org.dzrate.app.data

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream

/**
 * Pure file-system helpers for the rolling database backup directory.
 *
 * A backup is either `rates.before-<stamp>.db` (newest, plain copy) or
 * `.db.gz` (compressed older copy). Rotation sorts all backup files by
 * modification time (newest first), keeping [rotate] newest entries.
 */
object BackupFiles {
    const val PREFIX = "rates.before-"
    private const val BUFFER = 64 * 1024

    fun list(dir: File): List<File> =
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(PREFIX) && (it.name.endsWith(".db") || it.name.endsWith(".db.gz")) }
            ?.toList()
            ?: emptyList()

    fun newestFirst(files: Collection<File>): List<File> =
        files.sortedWith(
            compareByDescending<File> { it.lastModified() }.thenByDescending { it.name }
        )

    fun uniqueBackupFile(dir: File, stamp: String): File {
        var dest = File(dir, "$PREFIX$stamp.db")
        var n = 1
        while (dest.exists()) {
            dest = File(dir, "$PREFIX$stamp-$n.db")
            n++
        }
        return dest
    }

    /** Copy [src] to [dst] via a same-directory temp file so a crash never leaves a half file. */
    fun atomicCopy(src: File, dst: File): Boolean {
        val tmp = File(dst.parentFile, dst.name + ".tmp")
        try {
            FileInputStream(src).use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output, BUFFER) }
            }
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            return true
        } catch (_: Exception) {
            try { tmp.delete() } catch (_: Exception) {}
            return false
        }
    }

    /** Gzip a plain backup atomically and remove the plain source only after success. */
    fun compress(file: File): File? {
        if (!file.name.endsWith(".db")) return null
        val gz = File(file.parentFile, file.name + ".gz")
        val tmp = File(file.parentFile, gz.name + ".tmp")
        val mtime = file.lastModified()
        return try {
            FileInputStream(file).use { input ->
                GZIPOutputStream(FileOutputStream(tmp), BUFFER).use { output ->
                    input.copyTo(output, BUFFER)
                }
            }
            if (!tmp.renameTo(gz)) {
                tmp.copyTo(gz, overwrite = true)
                tmp.delete()
            }
            gz.setLastModified(mtime)
            if (!file.delete()) {
                // Keep the plain copy if it cannot be removed; rotation will still
                // account for it and the gz copy remains valid.
                return gz
            }
            gz
        } catch (_: Exception) {
            try { tmp.delete() } catch (_: Exception) {}
            null
        }
    }

    /** Compress every plain backup older than the newest backup. Returns compressed count. */
    fun compressOlder(dir: File): Int {
        val ordered = newestFirst(list(dir))
        var count = 0
        for (file in ordered.drop(1)) {
            if (!file.name.endsWith(".db")) continue
            if (compress(file) != null) count++
        }
        return count
    }

    /** Delete backups beyond the newest [keep]. Returns number of deleted files. */
    fun rotate(dir: File, keep: Int): Int {
        val safeKeep = keep.coerceAtLeast(1)
        val ordered = newestFirst(list(dir))
        var deleted = 0
        for (file in ordered.drop(safeKeep)) {
            if (file.delete()) deleted++
        }
        return deleted
    }

    /** Restore raw bytes from a plain or gzip backup to [dest] via a temp file. */
    fun extractTo(backup: File, dest: File): Boolean {
        val tmp = File(dest.parentFile, dest.name + ".restore.tmp")
        return try {
            if (backup.name.endsWith(".gz")) {
                java.util.zip.GZIPInputStream(FileInputStream(backup)).use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output, BUFFER) }
                }
            } else {
                FileInputStream(backup).use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output, BUFFER) }
                }
            }
            if (tmp.renameTo(dest)) {
                true
            } else {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
                true
            }
        } catch (_: IOException) {
            try { tmp.delete() } catch (_: Exception) {}
            false
        } catch (_: Exception) {
            try { tmp.delete() } catch (_: Exception) {}
            false
        }
    }
}
