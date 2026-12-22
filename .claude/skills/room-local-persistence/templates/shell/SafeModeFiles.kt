// platform (jvmCommonMain) — file operations of safe mode. No DI graph exists (the database did not
// open), so this class takes directories, not ports. It never writes to the database file.
package io.github.myorg.myapp.platform.safemode

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val DATABASE_FILE = "app.db"
private val DATABASE_FILE_SUFFIXES = listOf("", "-wal", "-shm")
private const val BACKUPS_DIRECTORY = "backups"

/** Temporary ZIP location in the cache (cleared by startup tasks, deleted by the caller after "Save as"). */
private const val SHARED_DIRECTORY = "shared"

/**
 * [filesDir] is the app's private directory (database + journal files, `backups/`); [cacheDir] the cache.
 *
 * "Save the data file" packages the raw database AND its WAL journal files as they are, byte for
 * byte — without `-wal` the main file can be missing the last transactions. Streamed, never read
 * into memory. The user keeps the ZIP or hands it to support; a later "Try again" after replacing
 * the file externally, or a build that understands the newer version, opens it again.
 */
class SafeModeFiles(
    private val filesDir: File,
    private val cacheDir: File,
) {
    fun zipDatabaseFiles(): File {
        val directory = File(cacheDir, SHARED_DIRECTORY).apply { mkdirs() }
        val zip = File.createTempFile("app-data-", ".zip", directory)
        ZipOutputStream(zip.outputStream().buffered()).use { out ->
            databaseFiles().forEach { file ->
                out.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        return zip
    }

    /** The database files that exist right now: main file and WAL journal — always as a set. */
    fun databaseFiles(): List<File> =
        DATABASE_FILE_SUFFIXES.map { File(filesDir, DATABASE_FILE + it) }.filter(File::isFile)

    /** The newest user-facing backup in the private directory, or `null`. Snapshots are NOT backups and are not listed. */
    fun latestBackup(): File? =
        File(filesDir, BACKUPS_DIRECTORY)
            .listFiles { file -> file.isFile && file.name.endsWith(".zip") }
            .orEmpty()
            .maxByOrNull(File::lastModified)
}

// Safe-mode controller (shell): events SaveDataFile | SaveLatestBackup | SendReport | Retry.
//   SaveDataFile  -> zipDatabaseFiles() -> system "Save as" (createFileFrom(name, "application/zip", zip)) -> delete temp
//   Retry         -> appGraph.retry(); appGraph.state.first { it !is GraphState.Opening }
//                    (the activity observes the state and swaps safe mode for the normal UI by itself)
//   SendReport    -> the problem-report bundle (log, stats, last crash) — NEVER the database file (personal data)
// The screen shows which case it is: NewerVersion -> "needs a newer app version"; Unreadable -> "cannot be read".
