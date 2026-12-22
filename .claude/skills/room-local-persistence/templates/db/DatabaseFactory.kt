package io.github.myorg.myapp.data.db

import androidx.room3.RoomDatabase
import androidx.room3.useReaderConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant

/** Internal snapshot root next to the database file: `db-snapshots/<instant>-v<fileVersion>/`. */
const val SNAPSHOTS_DIRECTORY: String = "db-snapshots"

/** Pre-migration snapshots kept; older ones are deleted when a new one is taken. */
const val SNAPSHOTS_KEPT: Int = 2

/**
 * Outcome of the single opening point. The data module does not see the domain, so the shell / DI
 * maps this to its typed `DatabaseOpenError` (templates/shell/AppGraph.kt). Three shapes, never an
 * exception escaping to the first screen:
 */
sealed interface DatabaseOpening<out T> {
    /** Open and migrated/validated; [snapshot] is the snapshot directory if a migration ran. */
    data class Opened<T>(
        val database: T,
        val snapshot: String?,
    ) : DatabaseOpening<T>

    /** The file was written by a NEWER build (`user_version` > [supportedVersion]). File untouched. */
    data class NewerVersion(
        val fileVersion: Int,
        val supportedVersion: Int,
    ) : DatabaseOpening<Nothing>

    /**
     * The file does not open: not a database, corrupt, identity-hash mismatch, or the migration
     * failed. If a snapshot had been taken, the file has already been put back from it byte for
     * byte ([restoredFrom]). The app must NOT delete or recreate the file.
     */
    data class Unreadable(
        val cause: Throwable,
        val restoredFrom: String?,
    ) : DatabaseOpening<Nothing>
}

/**
 * The ONLY place that calls `build()` on a `RoomDatabase.Builder`. Everything that happens before
 * Room sees the file happens here, with a bare SQLite connection:
 *
 * - no file / empty file               -> Room creates the schema; no snapshot;
 * - `0 < user_version < schemaVersion`  -> `wal_checkpoint(TRUNCATE)`, copy db + `-wal` + `-shm` into
 *                                          `db-snapshots/<instant>-v<N>/`, keep [SNAPSHOTS_KEPT], THEN
 *                                          Room migrates; migration fails -> file restored from the
 *                                          snapshot, outcome [DatabaseOpening.Unreadable];
 * - `user_version > schemaVersion`      -> [DatabaseOpening.NewerVersion], Room never opens it;
 * - not a database / corrupt            -> [DatabaseOpening.Unreadable].
 *
 * Room opens lazily; here the database is opened at once (one read) so migration and the identity
 * check happen before the first screen and their failure is an outcome, not a crash loop.
 * The bundled driver is set here so tests on the JVM and the device run the same SQLite build.
 */
object DatabaseFactory {
    suspend fun <T : RoomDatabase> open(
        path: String,
        builder: RoomDatabase.Builder<T>,
        schemaVersion: Int = SCHEMA_VERSION,
        clock: Clock = Clock.System,
    ): DatabaseOpening<T> =
        openFile(path, schemaVersion, clock) {
            val database =
                builder
                    .setDriver(BundledSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .addMigrations(*MIGRATIONS.toTypedArray())
                    .build()
            database.openNow()
            database
        }

    /**
     * The order above over an arbitrary [open]. Tests inject a "migration" made of bare-driver
     * statements to prove snapshot -> migrate -> restore-on-failure without a second schema version.
     */
    internal suspend fun <T> openFile(
        path: String,
        schemaVersion: Int,
        clock: Clock,
        open: suspend () -> T,
    ): DatabaseOpening<T> {
        // Reading the version and copying files are synchronous file operations; if they fail the
        // outcome is Unreadable and the file is as it was.
        val preparation =
            runCatching { prepareFile(path, schemaVersion, clock.now()) }
                .getOrElse { return DatabaseOpening.Unreadable(it, restoredFrom = null) }
        return when (preparation) {
            is Preparation.Newer -> DatabaseOpening.NewerVersion(preparation.fileVersion, schemaVersion)
            is Preparation.Ready -> openPrepared(path, preparation.snapshot, open)
        }
    }

    /** File version and, when below the current one, a snapshot — no migration starts without it. */
    private fun prepareFile(
        path: String,
        schemaVersion: Int,
        now: Instant,
    ): Preparation {
        // An empty file (missing or 0 bytes) is a new database. A non-empty file with version 0 (foreign, damaged,
        // half-created) gets a snapshot like 1..N-1: the ORM writes its schema into it and the old bytes cannot be
        // brought back without one.
        if (!fileHasContent(path)) return Preparation.Ready(snapshot = null)
        val fileVersion = readUserVersion(path)
        return when {
            fileVersion > schemaVersion -> Preparation.Newer(fileVersion)
            fileVersion in 0 until schemaVersion -> Preparation.Ready(takeSnapshot(path, fileVersion, now))
            else -> Preparation.Ready(snapshot = null)
        }
    }

    @Suppress("TooGenericExceptionCaught") // any failure to open = Unreadable outcome, never a startup crash
    private suspend fun <T> openPrepared(
        path: String,
        snapshot: String?,
        open: suspend () -> T,
    ): DatabaseOpening<T> =
        try {
            DatabaseOpening.Opened(open(), snapshot)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            snapshot?.let { restoreSnapshot(it, path) }
            DatabaseOpening.Unreadable(failure, restoredFrom = snapshot)
        }

    /** Snapshot root next to the database file. Internal: never listed, uploaded, restored or transferred. */
    fun snapshotsDirectory(path: String): String = pathIn(parentDirectory(path), SNAPSHOTS_DIRECTORY)

    private fun readUserVersion(path: String): Int =
        BundledSQLiteDriver().open(path, SQLITE_OPEN_READWRITE).use { connection -> connection.userVersion() }

    private fun takeSnapshot(
        path: String,
        fileVersion: Int,
        now: Instant,
    ): String {
        // Fold the WAL into the main file first: a copy of db + -wal + -shm taken mid-checkpoint
        // can be internally inconsistent; after TRUNCATE the main file alone is complete.
        BundledSQLiteDriver().open(path, SQLITE_OPEN_READWRITE).use { connection ->
            connection.prepare("PRAGMA wal_checkpoint(TRUNCATE)").use { it.step() }
        }
        val root = snapshotsDirectory(path)
        val directory = pathIn(root, "${snapshotStamp(now)}-v$fileVersion")
        deleteDirectory(directory)
        for (file in databaseFiles(path).filter(::fileExists)) {
            copyFile(file, pathIn(directory, nameOf(file, path)))
        }
        subdirectories(root).sortedDescending().drop(SNAPSHOTS_KEPT).forEach { deleteDirectory(pathIn(root, it)) }
        return directory
    }

    /** Put every database file back exactly as snapshotted; a journal file absent then is absent now. */
    private fun restoreSnapshot(
        directory: String,
        path: String,
    ) {
        databaseFiles(path).forEach { file ->
            val copy = pathIn(directory, nameOf(file, path))
            if (fileExists(copy)) copyFile(copy, file) else deleteFile(file)
        }
    }
}

private sealed interface Preparation {
    data class Newer(
        val fileVersion: Int,
    ) : Preparation

    data class Ready(
        val snapshot: String?,
    ) : Preparation
}

/** Open now (one read): Room creates or migrates on the first connection; on failure close and rethrow. */
@Suppress("TooGenericExceptionCaught")
private suspend fun RoomDatabase.openNow() {
    try {
        useReaderConnection { it.usePrepared("PRAGMA user_version") { statement -> statement.step() } }
    } catch (failure: Exception) {
        close()
        throw failure
    }
}

/** The database file and its WAL journal files — always handled as a set. */
private fun databaseFiles(path: String): List<String> = listOf(path, "$path-wal", "$path-shm")

/** Name inside the snapshot: database name plus journal suffix (`app.db`, `app.db-wal`). */
private fun nameOf(
    file: String,
    path: String,
): String = path.substringAfterLast('/').substringAfterLast('\\') + file.removePrefix(path)

/** Second precision, no colons (a directory name that sorts as time). */
private fun snapshotStamp(now: Instant): String = Instant.fromEpochSeconds(now.epochSeconds).toString().replace(':', '-')

private fun SQLiteConnection.userVersion(): Int =
    prepare("PRAGMA user_version").use { statement ->
        statement.step()
        statement.getLong(0).toInt()
    }
