package io.github.alelk.pws.database.mine

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import arrow.core.Either
import br.com.colman.kotest.FeatureSpec
import br.com.colman.kotest.android.extensions.robolectric.RobolectricTest
import io.github.alelk.pws.data.repository.room.transaction.RoomTransactionRunner
import io.github.alelk.pws.database.PwsDatabase
import io.github.alelk.pws.database.book.BookEntity
import io.github.alelk.pws.database.book.bookEntity
import io.github.alelk.pws.database.setupTimberForTest
import io.github.alelk.pws.database.withPwsSchema
import io.kotest.assertions.withClue
import io.kotest.core.test.Enabled
import io.kotest.core.test.TestCase
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.RandomSource
import io.kotest.property.arbitrary.next
import kotlinx.coroutines.withTimeout
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import kotlin.time.Duration.Companion.seconds

/**
 * Lock L3 (compatibility-mode half) of the domain refactoring (pws-core plan `2026-12-22_domain-refactoring`, README
 * §5 way 1; DR3): the same answers as pws-core `NestedTransactionJoinTest` (bundled driver), but on Room in
 * compatibility mode — a `SupportSQLiteOpenHelper` factory, as production opens the database
 * (`SupportOpenHelperFactory`, SQLCipher). A nested `inRwTransaction` JOINS the outer one: a nested `Left` rolls
 * nothing back by itself; an outer `Left` leaves nothing; an exception of the nested block caught by the outer one
 * keeps the nested writes. On Android a nested "unsuccessful" `beginTransaction` would otherwise poison the outer
 * transaction — the reason for DR3.
 *
 * Two factories: the framework SupportSQLite (always) and SQLCipher (when its native library loads on this JVM, as in
 * `SearchSchemaAndroidTest`; otherwise disabled with a reason — then the device run covers it).
 *
 * NOT RUN in the linux-arm64 sandbox (Robolectric cannot download android-all). Proven on the Mac before the merge
 * (README §7.5). Red-proof recipe (owed by 11.1 when switching on, on the Mac): before the runner change, `xscenario`
 * → `scenario` and run `./gradlew :data:db-android:testFullDebugUnitTest --tests '*NestedTransactionCompatModeTest'`;
 * expect "rows after an outer Left: expected [] but was [outer, inner]" and "rows after a caught nested exception:
 * expected [outer, inner] but was [outer]" (or a poisoned outer transaction); the guard must be green before and
 * after.
 */
@RobolectricTest(sdk = [34])
class NestedTransactionCompatModeTest :
  FeatureSpec({

    beforeContainer { setupTimberForTest() }

    fun context(): Context = ApplicationProvider.getApplicationContext()

    val sqlCipherLoaded: Boolean by lazy { runCatching { System.loadLibrary("sqlcipher") }.isSuccess }

    fun frameworkDb(): PwsDatabase = Room.inMemoryDatabaseBuilder(context(), PwsDatabase::class.java)
      .withPwsSchema()
      .build()

    fun sqlCipherDb(): PwsDatabase = Room.inMemoryDatabaseBuilder(context(), PwsDatabase::class.java)
      .openHelperFactory(SupportOpenHelperFactory("test-passphrase".toByteArray()))
      .withPwsSchema()
      .build()

    val rs = RandomSource.seeded(19L)
    fun twoBooks(): Pair<BookEntity, BookEntity> {
      val books = generateSequence { Arb.bookEntity().next(rs) }.distinctBy { it.id }.take(2).toList()
      return books[0] to books[1]
    }

    suspend fun PwsDatabase.rows(outer: BookEntity, inner: BookEntity): List<String> = listOfNotNull(
      bookDao().getById(outer.id)?.let { "outer" },
      bookDao().getById(inner.id)?.let { "inner" },
    )

    suspend fun withDb(open: () -> PwsDatabase, block: suspend (PwsDatabase, RoomTransactionRunner) -> Unit) {
      val db = open()
      try {
        block(db, RoomTransactionRunner(db))
      } finally {
        db.close()
      }
    }

    listOf("framework SupportSQLite" to ::frameworkDb, "SQLCipher" to ::sqlCipherDb).forEach { (name, open) ->
      val enabled: (TestCase) -> Enabled = {
        if (name != "SQLCipher" || sqlCipherLoaded) {
          Enabled.enabled
        } else {
          Enabled.disabled("SQLCipher native library is not loadable on this JVM")
        }
      }

      feature("L3 compat on $name") {

        scenario("L3 guard: a nested Left inside an outer Right keeps the outer and the nested writes")
          .config(enabledOrReasonIf = enabled) {
            withDb(open) { db, runner ->
              val (outer, inner) = twoBooks()
              val result = withTimeout(10.seconds) {
                runner.inRwTransaction {
                  db.bookDao().insert(outer)
                  runner.inRwTransaction {
                    db.bookDao().insert(inner)
                    Either.Left("nested refusal")
                  }
                  Either.Right("outer done")
                }
              }
              result shouldBe Either.Right("outer done")
              withClue("rows after a nested Left in an outer Right") {
                db.rows(outer, inner) shouldBe listOf("outer", "inner")
              }
            }
          }

        // PENDING(11.1)
        xscenario("L3: an outer Left leaves nothing, also the writes of a nested Right [PENDING(11.1)]")
          .config(enabledOrReasonIf = enabled) {
            withDb(open) { db, runner ->
              val (outer, inner) = twoBooks()
              val result = withTimeout(10.seconds) {
                runner.inRwTransaction {
                  db.bookDao().insert(outer)
                  runner.inRwTransaction {
                    db.bookDao().insert(inner)
                    Either.Right(Unit)
                  }
                  Either.Left("outer refusal")
                }
              }
              result shouldBe Either.Left("outer refusal")
              withClue("rows after an outer Left") { db.rows(outer, inner) shouldBe emptyList() }
            }
          }

        // PENDING(11.1)
        xscenario("L3: an outer Left after a nested Left leaves nothing [PENDING(11.1)]")
          .config(enabledOrReasonIf = enabled) {
            withDb(open) { db, runner ->
              val (outer, inner) = twoBooks()
              withTimeout(10.seconds) {
                runner.inRwTransaction {
                  db.bookDao().insert(outer)
                  runner.inRwTransaction {
                    db.bookDao().insert(inner)
                    Either.Left("nested refusal")
                  }
                }
              }
              withClue("rows after an outer Left (the nested one returned through)") {
                db.rows(outer, inner) shouldBe emptyList()
              }
            }
          }

        // PENDING(11.1)
        xscenario("L3: a nested exception caught by the outer block keeps the nested writes [PENDING(11.1)]")
          .config(enabledOrReasonIf = enabled) {
            withDb(open) { db, runner ->
              val (outer, inner) = twoBooks()
              withTimeout(10.seconds) {
                runner.inRwTransaction {
                  db.bookDao().insert(outer)
                  val caught = runCatching {
                    runner.inRwTransaction {
                      db.bookDao().insert(inner)
                      error("nested boom")
                    }
                  }
                  caught.isFailure shouldBe true
                  Either.Right(Unit)
                }
              }
              withClue("rows after a caught nested exception") {
                db.rows(outer, inner) shouldBe listOf("outer", "inner")
              }
            }
          }
      }
    }
  })
