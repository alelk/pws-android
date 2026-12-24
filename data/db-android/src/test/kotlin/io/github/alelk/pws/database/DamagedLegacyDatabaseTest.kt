package io.github.alelk.pws.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.test.core.app.ApplicationProvider
import br.com.colman.kotest.FeatureSpec
import br.com.colman.kotest.android.extensions.robolectric.RobolectricTest
import io.github.alelk.pws.database.helper.unzip
import io.github.alelk.pws.database.support.PwsDb2xDataProvider
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.File
import java.io.RandomAccessFile
import kotlin.io.path.createTempDirectory

/**
 * A damaged database of a previous version is never deleted (M8, plan 2026-12-23, step 17.4): Android's default
 * corruption handler removes the file of a database that reports damage, so the app passes its own.
 *
 * The damage: the root page of the `favorites` table is overwritten. The file still opens and its schema reads, the
 * other tables are whole, and reading the favorites reports "database disk image is malformed".
 *
 * See it red: remove the last argument of `openDatabase` in `openReadOnlyDatabase.kt`.
 */
@RobolectricTest(sdk = [34])
class DamagedLegacyDatabaseTest :
  FeatureSpec({

    beforeContainer { setupTimberForTest() }

    // Resolved lazily: the Robolectric environment exists only inside features, not at spec construction.
    val context by lazy { ApplicationProvider.getApplicationContext<Context>() }
    val fixture = File("src/test/resources/test-db/v11-rustore-2.3.1/pws.2.3.0.dbz")
    val dbName = "pws.2.3.0.db"

    fun legacyFile() = context.getDatabasePath(dbName)

    fun damageFavorites(file: File) {
      val rootPageSql = "SELECT rootpage FROM sqlite_master WHERE type = 'table' AND name = 'favorites'"
      val (pageSize, rootPage) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        fun number(sql: String) = db.rawQuery(sql, null).use { cursor ->
          check(cursor.moveToFirst())
          cursor.getLong(0)
        }
        number("PRAGMA page_size") to number(rootPageSql)
      }
      RandomAccessFile(file, "rw").use {
        it.seek((rootPage - 1) * pageSize)
        it.write(ByteArray(pageSize.toInt()) { 0xFF.toByte() })
      }
    }

    /** Places the damaged fixture where the app looks for it and returns its bytes. */
    fun placeDamagedDatabase(): ByteArray {
      context.getSharedPreferences("pws_legacy_migration", Context.MODE_PRIVATE).edit().clear().commit()
      // Own temp dir: the per-flavor test tasks of this module run in parallel.
      val tmp = createTempDirectory("pws-damaged-db-test").toFile()
      fixture.unzip(tmp)
      val target = legacyFile().apply { parentFile?.mkdirs() }
      File(tmp, dbName).copyTo(target, overwrite = true)
      tmp.deleteRecursively()
      damageFavorites(target)
      return target.readBytes()
    }

    feature("a previous database with a damaged table") {
      scenario("reading it fails and the file stays as it was") {
        val damaged = placeDamagedDatabase()

        openReadOnlyDatabase(legacyFile(), ByteArray(0))!!.use { source ->
          val error = PwsDb2xDataProvider(source).getFavorites().exceptionOrNull()
          error.shouldBeInstanceOf<SQLiteDatabaseCorruptException>()
        }

        legacyFile().exists() shouldBe true
        legacyFile().readBytes() shouldBe damaged
      }

      scenario("the migration reports a failure and keeps the file for a retry") {
        val damaged = placeDamagedDatabase()
        val db = pwsDbForTest(inMemory = true, "pws-db")

        val outcome = migrateDataFromPrevDatabase(context, db, ByteArray(0)).single()

        outcome.result shouldBe LegacyMigrationOutcome.Result.FAILED_RETRY
        legacyFile().exists() shouldBe true
        legacyFile().readBytes() shouldBe damaged
        db.close()
      }
    }
  })
