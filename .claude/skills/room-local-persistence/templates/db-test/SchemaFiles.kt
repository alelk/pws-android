// jvmTest — shared helpers of the schema/migration tests. Working directory = module directory.
package io.github.myorg.myapp.data.db.migration

import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.myorg.myapp.data.db.AppDatabase
import java.io.File
import java.security.MessageDigest
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory

/** Exported-schema root configured by `room3 { schemaDirectory("$projectDir/schemas") }`. */
internal const val SCHEMAS_ROOT = "schemas"

/** `schemas/<FQN>/<N>.json` for this database class. */
internal val SCHEMA_DIR = File("$SCHEMAS_ROOT/${AppDatabase::class.qualifiedName}")

internal fun schemaFile(version: Int): File = File(SCHEMA_DIR, "$version.json")

/** Versions with an exported schema file, ascending. Empty = export not configured (tests must go red). */
internal fun exportedSchemaVersions(): List<Int> =
    SCHEMA_DIR
        .listFiles { file -> file.isFile && file.extension == "json" }
        .orEmpty()
        .mapNotNull { it.nameWithoutExtension.toIntOrNull() }
        .sorted()

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/** The engine's own schema identity (`identityHash` inside `N.json`); Room compares it with the file on open. */
internal fun identityHashOf(version: Int): String =
    requireNotNull(IDENTITY_HASH.find(schemaFile(version).readText())) { "No identityHash in $version.json" }
        .groupValues[1]

private val IDENTITY_HASH = Regex(""""identityHash"\s*:\s*"([0-9a-f]+)"""")

/**
 * A database file of schema [version] exactly as a build of that version would leave it:
 * created by Room from the exported JSON (`MigrationTestHelper.createDatabase`), filled by [fill]
 * over a bare connection, WAL folded into the file, connection closed.
 */
internal suspend fun createDatabaseFromSchema(
    file: File,
    version: Int,
    fill: (SQLiteConnection) -> Unit = {},
) {
    val helper = MigrationTestHelper(Path(SCHEMAS_ROOT), file.toPath(), BundledSQLiteDriver(), AppDatabase::class)
    val connection = helper.createDatabase(version)
    try {
        connection.execSQL("PRAGMA foreign_keys = ON")
        fill(connection)
        connection.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
    } finally {
        connection.close()
    }
}

/** A fresh database path (file not created) in its own temp directory — snapshots land next to it. */
internal fun newDatabaseFile(prefix: String): File {
    val directory = createTempDirectory(prefix).toFile().apply { deleteOnExit() }
    return File(directory, "app.db")
}

/** `PRAGMA user_version` over a bare connection — what the factory reads before Room. */
internal fun userVersionOf(file: File): Int =
    BundledSQLiteDriver().open(file.absolutePath).use { connection ->
        connection.prepare("PRAGMA user_version").use { statement ->
            statement.step()
            statement.getLong(0).toInt()
        }
    }
