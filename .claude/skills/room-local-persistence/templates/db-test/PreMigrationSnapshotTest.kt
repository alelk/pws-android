package io.github.myorg.myapp.data.db.migration

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.myorg.myapp.data.db.AppDatabase
import io.github.myorg.myapp.data.db.DatabaseFactory
import io.github.myorg.myapp.data.db.DatabaseOpening
import io.github.myorg.myapp.data.db.SCHEMA_VERSION
import io.github.myorg.myapp.data.db.SNAPSHOTS_KEPT
import io.github.myorg.myapp.data.db.appDatabaseBuilder
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.File
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * The opening order on a real SQLite file: snapshot -> migrate -> on failure put the bytes back.
 * There is no shipped version 2, so "the version-2 build" is the same factory with
 * `schemaVersion = 2` and a "migration 1 -> 2" made of bare-driver statements injected through
 * `openFile` — this isolates exactly the order, without a second schema in the repository.
 */
class PreMigrationSnapshotTest :
    FunSpec({
        val clock = FixedClock(Instant.parse("2026-01-10T09:30:05Z"))

        test("v1 file under a v2 app: byte-identical snapshot in db-snapshots/<instant>-v1/, migration applied") {
            val file = newDatabaseFile("snapshot-")
            createDatabaseFromSchema(file, version = 1) { it.fillV1Sample() }
            val before = file.readBytes()

            val opening =
                DatabaseFactory.openFile(file.absolutePath, schemaVersion = 2, clock = clock) {
                    dryMigration(file, toVersion = 2)
                }

            val opened = opening.shouldBeInstanceOf<DatabaseOpening.Opened<Unit>>()
            val snapshot = File(opened.snapshot.shouldNotBeNull())
            snapshot.name shouldBe "2026-01-10T09-30-05Z-v1"
            snapshot.parentFile.name shouldBe "db-snapshots"
            File(snapshot, "app.db").readBytes().toList() shouldBe before.toList()
            userVersionOf(file) shouldBe 2
        }

        test("migration fails: file restored byte for byte, outcome Unreadable(restoredFrom), no WAL left") {
            val file = newDatabaseFile("snapshot-fail-")
            createDatabaseFromSchema(file, version = 1) { it.fillV1Sample() }
            val before = file.readBytes()

            val opening =
                DatabaseFactory.openFile(file.absolutePath, schemaVersion = 2, clock = clock) {
                    dryMigration(file, toVersion = 2)
                    error("migration 1 -> 2 failed half-way")
                }

            val unreadable = opening.shouldBeInstanceOf<DatabaseOpening.Unreadable>()
            unreadable.restoredFrom.shouldNotBeNull()
            unreadable.cause.message shouldBe "migration 1 -> 2 failed half-way"
            file.readBytes().toList() shouldBe before.toList()
            userVersionOf(file) shouldBe 1
            File("${file.path}-wal").exists() shouldBe false
        }

        test("file newer than the app (user_version = 7): NewerVersion, file untouched, no snapshot") {
            val file = newDatabaseFile("newer-")
            BundledSQLiteDriver().open(file.absolutePath).use { connection ->
                connection.execSQL("CREATE TABLE future (id TEXT PRIMARY KEY)")
                connection.execSQL("PRAGMA user_version = 7")
            }
            val before = file.readBytes()

            val opening = DatabaseFactory.open(file.absolutePath, appDatabaseBuilder(file.absolutePath))

            opening shouldBe DatabaseOpening.NewerVersion(fileVersion = 7, supportedVersion = SCHEMA_VERSION)
            file.readBytes().toList() shouldBe before.toList()
            File(file.parentFile, "db-snapshots").exists() shouldBe false
        }

        test("file is not a SQLite database: Unreadable without a snapshot, file untouched") {
            val file = newDatabaseFile("garbage-")
            val garbage = "this is not a database".repeat(200).encodeToByteArray()
            file.writeBytes(garbage)

            val opening = DatabaseFactory.open(file.absolutePath, appDatabaseBuilder(file.absolutePath))

            opening.shouldBeInstanceOf<DatabaseOpening.Unreadable>().restoredFrom.shouldBeNull()
            file.readBytes().toList() shouldBe garbage.toList()
        }

        test("no file: Room creates the schema, no snapshot; same version again: no snapshot") {
            val file = newDatabaseFile("new-")
            DatabaseFactory.open(file.absolutePath, appDatabaseBuilder(file.absolutePath), clock = clock)
                .shouldBeInstanceOf<DatabaseOpening.Opened<AppDatabase>>()
                .also { it.snapshot.shouldBeNull() }
                .database.close()
            userVersionOf(file) shouldBe SCHEMA_VERSION

            DatabaseFactory.open(file.absolutePath, appDatabaseBuilder(file.absolutePath), clock = clock)
                .shouldBeInstanceOf<DatabaseOpening.Opened<AppDatabase>>()
                .also { it.snapshot.shouldBeNull() }
                .database.close()
            File(file.parentFile, "db-snapshots").exists() shouldBe false
        }

        test("Room itself opens a v1 file after the snapshot: snapshot taken first, rows readable") {
            val file = newDatabaseFile("snapshot-room-")
            createDatabaseFromSchema(file, version = 1) { it.fillV1Sample() }
            val before = file.readBytes()

            val opening =
                DatabaseFactory.open(file.absolutePath, appDatabaseBuilder(file.absolutePath), schemaVersion = 2, clock = clock)

            val opened = opening.shouldBeInstanceOf<DatabaseOpening.Opened<AppDatabase>>()
            try {
                opened.database.recordDao().count() shouldBe 3
            } finally {
                opened.database.close()
            }
            File(opened.snapshot.shouldNotBeNull(), "app.db").readBytes().toList() shouldBe before.toList()
        }

        test("only the $SNAPSHOTS_KEPT newest snapshots are kept") {
            val file = newDatabaseFile("snapshot-rotation-")
            createDatabaseFromSchema(file, version = 1)
            val ticking = FixedClock(Instant.parse("2026-01-10T09:00:00Z"))

            repeat(4) {
                DatabaseFactory
                    .openFile(file.absolutePath, schemaVersion = 2, clock = ticking) { }
                    .shouldBeInstanceOf<DatabaseOpening.Opened<Unit>>()
                ticking.advance()
            }

            val snapshots = File(file.parentFile, "db-snapshots").list().orEmpty().sorted()
            snapshots shouldHaveSize SNAPSHOTS_KEPT
            snapshots shouldBe listOf("2026-01-10T09-02-00Z-v1", "2026-01-10T09-03-00Z-v1")
        }
    })

/** Three rows of the v1 shape over a bare connection (no Room, no DAO of the current version). */
private fun androidx.sqlite.SQLiteConnection.fillV1Sample() {
    repeat(3) { i -> execSQL("INSERT INTO record (id, title, created_at) VALUES ('r$i', 'record $i', $i)") }
}

/** A stand-in "migration 1 -> 2": one column and the version stamp, via the bare driver. */
private fun dryMigration(
    file: File,
    toVersion: Int,
) {
    BundledSQLiteDriver().open(file.absolutePath).use { connection ->
        connection.execSQL("ALTER TABLE record ADD COLUMN dry_run TEXT")
        connection.execSQL("PRAGMA user_version = $toVersion")
    }
}

private class FixedClock(
    private var instant: Instant,
) : Clock {
    override fun now(): Instant = instant

    fun advance() {
        instant += 1.minutes
    }
}
