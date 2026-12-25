package my.ondi.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.ondi.data.db.OndiDatabase
import my.ondi.domain.backup.BackupCrypto
import my.ondi.domain.backup.NotABackupException

class NewerBackupException : IOException("This backup was made by a newer version of the app")

/**
 * Backup = encrypted zip of a database snapshot. Backups from early versions also hold receipt photos, which are skipped.
 * Restore is staged: the file is fully decrypted, authenticated and checked, then swapped in on the next
 * start before Room opens. A crash or a wrong password can't damage the current data.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: OndiDatabase,
) {
    suspend fun export(to: Uri, password: CharArray) = withContext(Dispatchers.IO) {
        val snapshot = File(context.cacheDir, "backup-snapshot.db").apply { delete() }
        try {
            writeSnapshot(snapshot)
            val out = context.contentResolver.openOutputStream(to, "wt") ?: throw IOException("Can't write to that location")
            ZipOutputStream(BackupCrypto.encrypt(BufferedOutputStream(out), password)).use { zip ->
                zip.putNextEntry(ZipEntry(DB_ENTRY))
                snapshot.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        } finally {
            snapshot.delete()
            password.fill('\u0000')
        }
    }

    /** A consistent copy of the database even while the app is writing. */
    private fun writeSnapshot(to: File) {
        val d = db.openHelper.writableDatabase
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            d.execSQL("VACUUM INTO ?", arrayOf<Any?>(to.path))
            return
        }
        // Android 9 and 10 ship an SQLite without VACUUM INTO. Hold the write lock so nothing changes while the file is copied.
        // The database keeps no write-ahead log (see DataModule), so that one file is all there is.
        d.beginTransactionNonExclusive()
        try {
            context.getDatabasePath(OndiDatabase.NAME).copyTo(to, overwrite = true)
        } finally {
            d.endTransaction()
        }
    }

    /** After this returns, restart the process to finish. */
    suspend fun stageRestore(from: Uri, password: CharArray) = withContext(Dispatchers.IO) {
        val plain = File(context.cacheDir, "restore.zip")
        val work = File(context.filesDir, "restore-tmp").apply { deleteRecursively(); mkdirs() }
        try {
            val input = context.contentResolver.openInputStream(from) ?: throw IOException("Can't read that file")
            BufferedInputStream(input).use { i -> plain.outputStream().buffered().use { o -> BackupCrypto.decrypt(i, password, o) } }
            ZipInputStream(plain.inputStream().buffered()).use { zip ->
                val found = generateSequence { zip.nextEntry }.any { it.name == DB_ENTRY }
                if (found) File(work, DB_ENTRY).outputStream().use { zip.copyTo(it) }
            }
            checkDatabase(File(work, DB_ENTRY))
            val staged = stagedDir(context).apply { deleteRecursively() }
            if (!work.renameTo(staged)) throw IOException("Not enough space to restore")
        } finally {
            plain.delete()
            work.deleteRecursively()
            password.fill('\u0000')
        }
    }

    private fun checkDatabase(f: File) {
        if (!f.exists()) throw NotABackupException()
        try {
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { d ->
                if (d.version > OndiDatabase.VERSION) throw NewerBackupException()
                val ok = d.rawQuery("PRAGMA quick_check(1)", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
                val ours = d.rawQuery("SELECT COUNT(*) FROM sqlite_master WHERE name IN ('room_master_table','expenses','categories')", null)
                    .use { c -> c.moveToFirst() && c.getInt(0) == 3 }
                if (!ok || !ours) throw NotABackupException()
                // Makes the clean-up wait until tomorrow, so there is time to export something old from this backup.
                if (d.version >= 5) d.execSQL("UPDATE upkeep SET lastRun = '2000-01-01'")
            }
        } catch (_: SQLiteException) {
            throw NotABackupException()
        }
    }

    companion object {
        private const val DB_ENTRY = "database.db"
        private fun stagedDir(context: Context) = File(context.filesDir, "restore-ready")

        /** Must run before Room opens the database. Every step can be repeated if the process dies halfway. */
        fun applyStagedRestore(context: Context) {
            val staged = stagedDir(context)
            if (!staged.exists()) return
            val target = context.getDatabasePath(OndiDatabase.NAME)
            val newDb = File(staged, DB_ENTRY)
            if (newDb.exists()) {
                target.parentFile?.mkdirs()
                // Whatever SQLite left beside the old file must go first, or it could be replayed onto the restored one.
                listOf("-journal", "-wal", "-shm").forEach { File(target.path + it).delete() }
                check(newDb.renameTo(target)) { "restore swap failed" }
            }
            staged.deleteRecursively()
        }
    }
}
