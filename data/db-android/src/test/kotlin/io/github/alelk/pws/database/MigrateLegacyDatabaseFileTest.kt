package io.github.alelk.pws.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.execSQL
import androidx.room.useWriterConnection
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import br.com.colman.kotest.FeatureSpec
import br.com.colman.kotest.android.extensions.robolectric.RobolectricTest
import io.github.alelk.pws.database.helper.unzip
import io.github.alelk.pws.database.support.BookMigrationData
import io.github.alelk.pws.database.support.PwsDb2xDataProvider
import io.github.alelk.pws.domain.core.ids.SongNumberId
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * End-to-end legacy migration through the real file lookup ([migrateDataFromPrevDatabase]), as it
 * runs on an in-place update: the legacy file sits next to the new `pws.db` under its original name.
 *
 * Fixtures:
 * - `v11-rustore-2.3.1` — the database shipped in the published fork APK 2.3.1, trimmed to three books
 *   (PV3300, PV800, YunostIisusu) with user data in all of them; built by
 *   `tools/make-rustore-fork-db-fixture.py`.
 * - `v11-with-user-data` (Room v11, the fork's schema) placed under the fork's file name.
 */
@RobolectricTest(sdk = [34])
class MigrateLegacyDatabaseFileTest :
  FeatureSpec({

    beforeContainer { setupTimberForTest() }

    // Resolved lazily: the Robolectric environment exists only inside features, not at spec construction.
    val context by lazy { ApplicationProvider.getApplicationContext<Context>() }
    val v11Fixture = File("src/test/resources/test-db/v11-with-user-data/pws.2.0.0.dbz") to "pws.2.0.0.db"
    val forkFixture = File("src/test/resources/test-db/v11-rustore-2.3.1/pws.2.3.0.dbz") to "pws.2.3.0.db"
    val forkDbName = "pws.2.3.0.db"

    fun legacyFile() = context.getDatabasePath(forkDbName)
    fun quarantinedFile() = File(legacyFile().parentFile, "$LEGACY_QUARANTINE_DIR/$forkDbName")

    /** Places the fixture where the fork kept its database and clears any state of previous runs. */
    fun placeForkDatabase(fixture: Pair<File, String> = v11Fixture) {
      context.getSharedPreferences("pws_legacy_migration", Context.MODE_PRIVATE).edit().clear().commit()
      quarantinedFile().parentFile!!.deleteRecursively()
      // Own temp dir: the per-flavor test tasks of this module run in parallel.
      val tmp = createTempDirectory("pws-legacy-file-test").toFile()
      fixture.first.unzip(tmp)
      val target = legacyFile().apply { parentFile?.mkdirs() }
      File(tmp, fixture.second).copyTo(target, overwrite = true)
      tmp.deleteRecursively()
    }

    suspend fun sourceBooks(): List<BookMigrationData> =
      openReadOnlyDatabase(legacyFile(), ByteArray(0))!!.use { PwsDb2xDataProvider(it).getBooks().getOrThrow() }

    suspend fun sourceFavoriteCount(): Int =
      openReadOnlyDatabase(legacyFile(), ByteArray(0))!!.use { PwsDb2xDataProvider(it).getFavorites().getOrThrow().distinct().size }

    /**
     * Installs [books] into [db] the way a songbook install does (simulates seeding / later installs).
     * Like BookImporterImpl, songs that already exist are left in place: re-inserting them (REPLACE)
     * would cascade-delete their song numbers, favorites and history.
     */
    suspend fun installBooks(db: PwsDatabase, books: List<BookMigrationData>) = db.withTransaction {
      val newSongs = books.flatMap { it.songs }.distinctBy { it.id }.filter { db.songDao().getById(it.id) == null }
      db.songDao().insertOrReplace(newSongs)
      books.forEach { data ->
        db.bookDao().update(data.book)
        db.bookStatisticDao().upsert(data.bookStatistic)
        data.songNumbers.forEach { sn -> runCatching { db.songNumberDao().insert(sn) } }
        db.installedBookDao().upsert(data.installedBook)
      }
    }

    feature("T-A01: the RuStore fork database pws.2.3.0.db is migrated on update") {
      placeForkDatabase()
      val expectedFavorites = sourceFavoriteCount()
      val db = pwsDbForTest(inMemory = true, "pws-db")

      val outcomes = migrateDataFromPrevDatabase(context, db, ByteArray(0))

      scenario("the fork database is found and fully migrated") {
        outcomes shouldHaveSize 1
        outcomes.single().sourceName shouldBe forkDbName
        outcomes.single().result shouldBe LegacyMigrationOutcome.Result.COMPLETE
        outcomes.single().report!!.isComplete shouldBe true
      }

      scenario("books, favorites and history land in the new database") {
        db.bookDao().count() shouldBe 9
        expectedFavorites shouldBeGreaterThan 0
        db.favoriteDao().count() shouldBe expectedFavorites
        db.historyDao().count() shouldBe 10
      }

      scenario("the source file is quarantined, not deleted") {
        legacyFile().exists() shouldBe false
        quarantinedFile().exists() shouldBe true
      }

      scenario("a second run finds nothing to migrate") {
        migrateDataFromPrevDatabase(context, db, ByteArray(0)) shouldHaveSize 0
      }
    }

    feature("a record that cannot be read") {
      placeForkDatabase(forkFixture)
      SQLiteDatabase.openDatabase(legacyFile().path, null, SQLiteDatabase.OPEN_READWRITE).use { source ->
        source.execSQL("UPDATE history SET access_timestamp = 'yesterday' WHERE id = (SELECT min(id) FROM history)")
      }
      val db = pwsDbForTest(inMemory = true, "pws-db")

      val outcome = migrateDataFromPrevDatabase(context, db, ByteArray(0)).single()

      scenario("the others are here, and the outcome says that one is not") {
        outcome.result shouldBe LegacyMigrationOutcome.Result.PARTIAL_RETRY
        outcome.report!!.skipped shouldBe 1
        outcome.report!!.history shouldBe MigrationCount(4, 4)
        db.historyDao().count() shouldBe 4
        quarantinedFile().exists() shouldBe true
      }
    }

    // Only that the recheck is wired into the start: a database that the present passphrase opens. What it brings back needs SQLCipher.
    feature("DS20: an encrypted database in quarantine is looked at on the start of the app") {
      placeForkDatabase()
      legacyFile().delete()
      val quarantined = File(quarantinedFile().parentFile, "pws.3.2.3.db")
      quarantined.parentFile!!.mkdirs()
      SQLiteDatabase.openOrCreateDatabase(quarantined, null).close()
      val db = pwsDbForTest(inMemory = true, "pws-db")

      val outcomes = migrateDataFromPrevDatabase(context, db, ByteArray(0))

      scenario("it is marked as readable and stays where it is") {
        outcomes shouldHaveSize 0
        context.getSharedPreferences("pws_legacy_migration", Context.MODE_PRIVATE).getString("quarantine:pws.3.2.3.db", null) shouldBe "read"
        quarantined.exists() shouldBe true
      }
    }

    feature("an insert that fails in the middle of the books") {
      placeForkDatabase(forkFixture)
      val db = pwsDbForTest(inMemory = true, "pws-db")
      db.useWriterConnection {
        it.execSQL("CREATE TRIGGER refuse BEFORE INSERT ON song_numbers WHEN NEW.book_id = 'PV800' BEGIN SELECT RAISE(ABORT, 'refused'); END")
      }

      val outcome = migrateDataFromPrevDatabase(context, db, ByteArray(0)).single()

      scenario("no book at all, and the file stays") {
        outcome.result shouldBe LegacyMigrationOutcome.Result.FAILED_RETRY
        db.bookDao().count() shouldBe 0
        db.songDao().count() shouldBe 0
        legacyFile().exists() shouldBe true
        quarantinedFile().exists() shouldBe false
      }
    }

    feature("T-A02/T-A03: a book installed before the migration does not lose data of other books") {
      placeForkDatabase()
      val books = sourceBooks()
      val favoriteBookIds = openReadOnlyDatabase(legacyFile(), ByteArray(0))!!
        .use { PwsDb2xDataProvider(it).getFavorites().getOrThrow() }
        .map { it.bookId }.toSet()
      // "Book A": a book the user has no favorites in — stands for the seeded PV3300.
      val bookA = books.first { it.book.id !in favoriteBookIds }
      val expectedFavorites = sourceFavoriteCount()
      val db = pwsDbForTest(inMemory = true, "pws-db")
      installBooks(db, listOf(bookA))

      val records = WaitingRecords(db)

      val first = migrateDataFromPrevDatabase(context, db, ByteArray(0), records).single()

      scenario("the records of the other books wait for them; the source file is in quarantine at once") {
        first.result shouldBe LegacyMigrationOutcome.Result.PARTIAL_RETRY
        first.report!!.favorites.migrated shouldBeLessThan first.report!!.favorites.found
        records.waiting!!.favorites!! shouldHaveSize expectedFavorites
        legacyFile().exists() shouldBe false
        quarantinedFile().exists() shouldBe true
      }

      scenario("after the remaining books are installed, everything is there and nothing waits") {
        installBooks(db, books - bookA)
        records.apply()
        db.favoriteDao().count() shouldBe expectedFavorites
        db.historyDao().count() shouldBe 10
        records.waiting shouldBe null
      }
    }

    feature("T-A03: records whose books never come wait, and the source file is not read again") {
      placeForkDatabase()
      val books = sourceBooks()
      val favoriteBookIds = openReadOnlyDatabase(legacyFile(), ByteArray(0))!!
        .use { PwsDb2xDataProvider(it).getFavorites().getOrThrow() }
        .map { it.bookId }.toSet()
      val db = pwsDbForTest(inMemory = true, "pws-db")
      installBooks(db, listOf(books.first { it.book.id !in favoriteBookIds }))
      val records = WaitingRecords(db)

      val launches = List(LEGACY_MAX_ATTEMPTS) { migrateDataFromPrevDatabase(context, db, ByteArray(0), records) }

      scenario("the first launch quarantines the file, the others find nothing") {
        launches.map { launch -> launch.map { it.result } } shouldBe
          listOf(listOf(LegacyMigrationOutcome.Result.PARTIAL_RETRY)) + List(LEGACY_MAX_ATTEMPTS - 1) { emptyList() }
        legacyFile().exists() shouldBe false
        quarantinedFile().exists() shouldBe true
      }

      scenario("the records still wait") {
        records.waiting!!.favorites!!.map { it.bookId }.toSet() shouldBe favoriteBookIds
      }
    }

    feature("the source file cannot be moved to quarantine") {
      placeForkDatabase(forkFixture)
      val quarantine = quarantinedFile().parentFile!!
      quarantine.deleteRecursively()
      quarantine.writeText("a file where the directory must be")
      val db = pwsDbForTest(inMemory = true, "pws-db")
      val first = migrateDataFromPrevDatabase(context, db, ByteArray(0)).single()

      scenario("the user's changes survive the next launch: a removed favorite, an edited song, a cleared history") {
        first.result shouldBe LegacyMigrationOutcome.Result.COMPLETE
        legacyFile().exists() shouldBe true
        val removed = db.favoriteDao().getAllFlow().first().first()
        db.favoriteDao().deleteBySongNumberId(SongNumberId(removed.bookId, removed.songId))
        val song = db.songDao().getAllEdited().first().song
        db.songDao().update(song.copy(lyric = "edited here"))
        db.historyDao().getAllFlow().first().forEach { db.historyDao().delete(it) }

        migrateDataFromPrevDatabase(context, db, ByteArray(0)) shouldHaveSize 0

        db.favoriteDao().count() shouldBe 3
        db.songDao().getById(song.id)!!.lyric shouldBe "edited here"
        db.historyDao().count() shouldBe 0
        quarantine.delete()
      }
    }

    feature("T-A04: real fork 2.3.1 database - user data in PV3300 and in other books survives the upgrade") {
      placeForkDatabase(forkFixture)
      val books = sourceBooks()
      val db = pwsDbForTest(inMemory = true, "pws-db")

      // The startup order the shell guarantees: legacy migration first, seeding PV3300 afterwards.
      val outcome = migrateDataFromPrevDatabase(context, db, ByteArray(0)).single()
      installBooks(db, books.filter { it.book.id.identifier == "PV3300" }) // seed re-imports its own book

      scenario("migration is complete and the source is quarantined") {
        outcome.result shouldBe LegacyMigrationOutcome.Result.COMPLETE
        outcome.report!!.isComplete shouldBe true
        quarantinedFile().exists() shouldBe true
      }

      scenario("favorites, history, edited songs and tags of all three books are present") {
        db.bookDao().count() shouldBe 3
        db.favoriteDao().count() shouldBe 4
        db.historyDao().count() shouldBe 5
        outcome.report!!.favorites shouldBe MigrationCount(4, 4)
        outcome.report!!.history shouldBe MigrationCount(5, 5)
        // 2 edited songs; one of them is in two books, and edits are counted per (book, number) entry.
        outcome.report!!.editedSongs shouldBe MigrationCount(3, 3)
        val customTag = db.tagDao().getAllByName("Мои любимые").single()
        customTag.predefined shouldBe false
        outcome.report!!.tags.found shouldBeGreaterThan 3
      }
    }

    feature("C2 regression: PV3300 seeded before the migration - data of other books waits for them, not lost") {
      placeForkDatabase(forkFixture)
      val books = sourceBooks()
      val db = pwsDbForTest(inMemory = true, "pws-db")
      installBooks(db, books.filter { it.book.id.identifier == "PV3300" })

      val outcome = migrateDataFromPrevDatabase(context, db, ByteArray(0)).single()

      scenario("PV3300 favorites are migrated, the rest waits; the source file is in quarantine") {
        outcome.result shouldBe LegacyMigrationOutcome.Result.PARTIAL_RETRY
        outcome.report!!.favorites shouldBe MigrationCount(found = 4, migrated = 2)
        legacyFile().exists() shouldBe false
        quarantinedFile().exists() shouldBe true
        db.favoriteDao().count() shouldBe 2
      }
    }
  })
