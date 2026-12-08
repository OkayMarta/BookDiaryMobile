package com.example.bookdiarymobile.ui

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bookdiarymobile.data.BookDatabase
import com.example.bookdiarymobile.data.BookRepository
import com.example.bookdiarymobile.utils.CoverPathResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject

/**
 * Перелічення, що представляє можливі стани процесу експорту даних.
 * Використовується для інформування UI про хід операції.
 */
enum class ExportStatus { IDLE, IN_PROGRESS, SUCCESS, FAILED }

/**
 * Перелічення, що представляє можливі стани процесу імпорту даних.
 * Використовується для інформування UI про хід операції.
 */
enum class ImportStatus { IDLE, IN_PROGRESS, SUCCESS, FAILED }

private const val TAG = "BackupViewModel"

/**
 * ViewModel для екрану резервного копіювання ([BackupFragment]).
 *
 * Відповідає за безпечний експорт та атомарний імпорт бази даних і обкладинок
 * із перевіркою цілісності архіву та захистом від Zip Slip.
 */
@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val repository: BookRepository,
    private val database: BookDatabase
) : ViewModel() {

    private val _exportStatus = MutableStateFlow(ExportStatus.IDLE)
    val exportStatus = _exportStatus.asStateFlow()

    private val _importStatus = MutableStateFlow(ImportStatus.IDLE)
    val importStatus = _importStatus.asStateFlow()

    /**
     * Виконує експорт даних додатку (бази даних та обкладинок) в один ZIP-архів.
     * Операція виконується у фоновому потоці (`Dispatchers.IO`).
     */
    fun exportData(destinationUri: Uri) {
        if (_exportStatus.value == ExportStatus.IN_PROGRESS) return
        viewModelScope.launch(Dispatchers.IO) {
            _exportStatus.value = ExportStatus.IN_PROGRESS
            val tempDir = File(appContext.cacheDir, "backup_temp")
            try {
                if (tempDir.exists()) {
                    tempDir.deleteRecursively()
                }
                tempDir.mkdirs()

                val tempDbDir = File(tempDir, "databases").apply { mkdirs() }
                val tempCoversDir = File(File(tempDir, "files"), CoverPathResolver.COVERS_DIR_NAME).apply { mkdirs() }

                // Примусово скидаємо стан журналу SQLite перед копіюванням файлу бази даних
                database.openHelper.writableDatabase
                    .query("PRAGMA wal_checkpoint(TRUNCATE)")
                    .use { it.moveToFirst() }

                val dbFile = appContext.getDatabasePath(DATABASE_NAME)
                if (!dbFile.exists()) {
                    throw IOException("Database file not found at ${dbFile.absolutePath}")
                }
                dbFile.copyTo(File(tempDbDir, dbFile.name), overwrite = true)

                val books = repository.getAllBooksForBackup()
                books.forEach { book ->
                    val coverFile = CoverPathResolver.resolve(appContext, book.coverImagePath)
                    if (coverFile != null && coverFile.exists()) {
                        coverFile.copyTo(File(tempCoversDir, coverFile.name), overwrite = true)
                    }
                }

                val outputStream = appContext.contentResolver.openOutputStream(destinationUri)
                    ?: throw IOException("Unable to open output stream for destination URI")
                outputStream.use { os ->
                    ZipOutputStream(os).use { zos ->
                        zipSubFolder(zos, tempDir, tempDir.path.length)
                    }
                }

                _exportStatus.value = ExportStatus.SUCCESS
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                _exportStatus.value = ExportStatus.FAILED
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }

    /**
     * Виконує безпечний імпорт даних із ZIP-архіву:
     * 1. Розархівовує у тимчасову папку з перевіркою Zip Slip та білого списку шляхів.
     * 2. Валідує SQLite-файл (заголовок, цілісність, наявність таблиці `books`).
     * 3. Лише після успішної валідації закриває БД, створює резервну копію для відкату
     *    та атомарно замінює робочі файли (з автоматичним відкатом у разі збою).
     */
    fun importData(sourceUri: Uri) {
        if (_importStatus.value == ImportStatus.IN_PROGRESS) return
        viewModelScope.launch(Dispatchers.IO) {
            _importStatus.value = ImportStatus.IN_PROGRESS
            val stagingDir = File(appContext.cacheDir, "import_staging")
            val rollbackDir = File(appContext.cacheDir, "import_rollback")
            try {
                if (stagingDir.exists()) stagingDir.deleteRecursively()
                if (rollbackDir.exists()) rollbackDir.deleteRecursively()
                stagingDir.mkdirs()

                // Крок 1: Розархівація у тимчасову папку з суворим захистом Zip Slip та allowlist
                extractAndValidateArchive(sourceUri, stagingDir)

                // Крок 2: Валідація бази даних до будь-якої зміни робочих файлів
                val stagedDbFile = File(stagingDir, DB_ENTRY_PATH)
                validateSqliteDatabase(stagedDbFile)

                // Крок 3: Закриття Room, бекап поточних даних для відкату та заміна файлів
                val liveDbFile = appContext.getDatabasePath(DATABASE_NAME)
                val liveDbDir = liveDbFile.parentFile
                    ?: throw IOException("Database directory is unavailable")
                val liveCoversDir = CoverPathResolver.getCoversDir(appContext)
                val stagedCoversDir = File(stagingDir, COVERS_ENTRY_PREFIX.trimEnd('/'))

                val rollbackDbDir = File(rollbackDir, "databases")
                val rollbackCoversDir = File(rollbackDir, "covers")
                rollbackDir.mkdirs()

                database.close()

                if (liveDbDir.exists()) {
                    liveDbDir.copyRecursively(rollbackDbDir, overwrite = true)
                }
                if (liveCoversDir.exists()) {
                    liveCoversDir.copyRecursively(rollbackCoversDir, overwrite = true)
                }

                try {
                    if (liveDbDir.exists()) {
                        liveDbDir.deleteRecursively()
                    }
                    liveDbDir.mkdirs()
                    stagedDbFile.copyTo(File(liveDbDir, DATABASE_NAME), overwrite = true)

                    if (liveCoversDir.exists()) {
                        liveCoversDir.deleteRecursively()
                    }
                    liveCoversDir.mkdirs()
                    if (stagedCoversDir.exists()) {
                        stagedCoversDir.listFiles()?.forEach { coverFile ->
                            if (coverFile.isFile) {
                                coverFile.copyTo(File(liveCoversDir, coverFile.name), overwrite = true)
                            }
                        }
                    }

                    if (!liveDbFile.exists() || liveDbFile.length() == 0L) {
                        throw IOException("Restored database file is missing or empty")
                    }
                } catch (swapError: Exception) {
                    Log.e(TAG, "Swap failed, restoring previous data from rollback", swapError)
                    restoreFromRollback(rollbackDbDir, liveDbDir, rollbackCoversDir, liveCoversDir)
                    throw swapError
                }

                _importStatus.value = ImportStatus.SUCCESS
            } catch (e: Exception) {
                Log.e(TAG, "Import failed", e)
                _importStatus.value = ImportStatus.FAILED
            } finally {
                stagingDir.deleteRecursively()
                rollbackDir.deleteRecursively()
            }
        }
    }

    private fun extractAndValidateArchive(sourceUri: Uri, stagingDir: File) {
        val inputStream = appContext.contentResolver.openInputStream(sourceUri)
            ?: throw IOException("Unable to open input stream for backup file")

        val stagingCanonicalPrefix = stagingDir.canonicalPath + File.separator
        var extractedFileCount = 0

        inputStream.use { stream ->
            ZipInputStream(stream).use { zis ->
                var zipEntry: ZipEntry? = zis.nextEntry
                while (zipEntry != null) {
                    val normalizedName = zipEntry.name.replace('\\', '/').trimStart('/')
                    if (normalizedName.isEmpty()) {
                        zis.closeEntry()
                        zipEntry = zis.nextEntry
                        continue
                    }

                    if (!isAllowedEntry(normalizedName, zipEntry.isDirectory)) {
                        throw SecurityException("Disallowed entry in backup archive: $normalizedName")
                    }

                    val outFile = File(stagingDir, normalizedName)
                    if (!outFile.canonicalPath.startsWith(stagingCanonicalPrefix)) {
                        throw SecurityException("Zip Slip vulnerability detected: $normalizedName")
                    }

                    if (zipEntry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            zis.copyTo(fos)
                        }
                        extractedFileCount++
                    }

                    zis.closeEntry()
                    zipEntry = zis.nextEntry
                }
            }
        }

        if (extractedFileCount == 0) {
            throw IOException("Backup archive is empty or invalid")
        }
    }

    private fun isAllowedEntry(normalizedName: String, isDirectory: Boolean): Boolean {
        if (normalizedName.contains("..")) return false

        if (isDirectory) {
            val dirPath = if (normalizedName.endsWith("/")) normalizedName else "$normalizedName/"
            return dirPath in ALLOWED_DIRECTORIES
        }

        if (normalizedName == DB_ENTRY_PATH) return true

        if (normalizedName.startsWith(COVERS_ENTRY_PREFIX)) {
            val fileName = normalizedName.removePrefix(COVERS_ENTRY_PREFIX)
            return fileName.isNotEmpty() && !fileName.contains('/') && fileName != "." && fileName != ".."
        }

        return false
    }

    private fun validateSqliteDatabase(dbFile: File) {
        if (!dbFile.exists() || dbFile.length() < SQLITE_HEADER.size) {
            throw IOException("Backup archive does not contain a valid database file")
        }

        val header = ByteArray(SQLITE_HEADER.size)
        FileInputStream(dbFile).use { fis ->
            val bytesRead = fis.read(header)
            if (bytesRead != SQLITE_HEADER.size || !header.contentEquals(SQLITE_HEADER)) {
                throw IOException("Invalid SQLite database header")
            }
        }

        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { sqliteDb ->
            sqliteDb.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                if (!cursor.moveToFirst() || !cursor.getString(0).equals("ok", ignoreCase = true)) {
                    throw IOException("SQLite integrity check failed")
                }
            }

            sqliteDb.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
                arrayOf("books")
            ).use { cursor ->
                if (!cursor.moveToFirst()) {
                    throw IOException("Backup database does not contain required 'books' table")
                }
            }
        }
    }

    private fun restoreFromRollback(
        rollbackDbDir: File,
        liveDbDir: File,
        rollbackCoversDir: File,
        liveCoversDir: File
    ) {
        try {
            if (liveDbDir.exists()) liveDbDir.deleteRecursively()
            if (rollbackDbDir.exists()) {
                rollbackDbDir.copyRecursively(liveDbDir, overwrite = true)
            }
            if (liveCoversDir.exists()) liveCoversDir.deleteRecursively()
            if (rollbackCoversDir.exists()) {
                rollbackCoversDir.copyRecursively(liveCoversDir, overwrite = true)
            }
        } catch (rollbackError: Exception) {
            Log.e(TAG, "Rollback restoration failed", rollbackError)
        }
    }

    fun resetExportStatus() { _exportStatus.value = ExportStatus.IDLE }

    fun resetImportStatus() { _importStatus.value = ImportStatus.IDLE }

    private fun zipSubFolder(zos: ZipOutputStream, folder: File, basePathLength: Int) {
        folder.listFiles()?.forEach { file ->
            if (file.isDirectory) {
                zipSubFolder(zos, file, basePathLength)
            } else {
                FileInputStream(file).use { fis ->
                    val relativePath = file.path.substring(basePathLength + 1).replace('\\', '/')
                    val zipEntry = ZipEntry(relativePath)
                    zos.putNextEntry(zipEntry)
                    fis.copyTo(zos)
                    zos.closeEntry()
                }
            }
        }
    }

    companion object {
        private const val DATABASE_NAME = "books_database"
        private const val DB_ENTRY_PATH = "databases/$DATABASE_NAME"
        private const val COVERS_ENTRY_PREFIX = "files/${CoverPathResolver.COVERS_DIR_NAME}/"
        private val ALLOWED_DIRECTORIES = setOf(
            "databases/",
            "files/",
            COVERS_ENTRY_PREFIX
        )
        private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    }
}
