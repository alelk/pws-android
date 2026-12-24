@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.core.Color
import io.github.alelk.pws.domain.core.ids.TagId
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.BookPreference
import io.github.alelk.pws.portable.model.Tag
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * The safety copy next to the database (plan 2026-12-23, step 20.4): when it is written and when it never is.
 *
 * The mine: on the day the database is lost the copy is stale, empty, or half of what it was - written over by the very launch that
 * lost the data.
 */
class SafetyCopyTest :
  FunSpec({

    // ---- when ----

    test("written after the user leaves the app, not before; the next launch reads it back") {
      runTest {
        val app = Leaving(this, tempdir())
        runCurrent()
        app.file.exists() shouldBe false

        app.leave()

        app.copy() shouldBe OLD_PHONE
        app.safetyCopy.restorable() shouldBe OLD_PHONE
      }
    }

    test("at most once a minute: a leaving that comes sooner waits for the end of it, several of them are one export") {
      runTest {
        val app = Leaving(this, tempdir())
        app.leave()
        app.data = MORE
        repeat(3) { app.leave() }
        advanceTimeBy(SafetyCopy.INTERVAL - 1.seconds)
        app.exports shouldBe 1
        app.copy() shouldBe OLD_PHONE

        advanceTimeBy(2.seconds)

        app.exports shouldBe 2
        app.copy() shouldBe MORE
        advanceTimeBy(SafetyCopy.INTERVAL * 5)
        app.exports shouldBe 2
      }
    }

    test("nothing but the time of the export has changed: the file is not written again") {
      runTest {
        val app = Leaving(this, tempdir())
        app.leave()
        app.data = OLD_PHONE.copy(metadata = METADATA.copy(createdAt = LATER))
        app.leaveAfterAMinute()

        app.writes shouldBe listOf(SafetyCopy.FILE_NAME)
        app.copy()?.metadata?.createdAt shouldBe METADATA.createdAt
      }
    }

    test("pair: any change of the data is written, with the time of its export") {
      val changes = mapOf(
        "a favorite removed" to OLD_PHONE.copy(favorites = listOf(BOOK_1 no 1)),
        "the theme" to OLD_PHONE.copy(settings = mapOf("app-theme" to "light")),
        "a priority" to OLD_PHONE.copy(bookPreferences = listOf(BookPreference(BOOK_1, 1))),
        "a text of a song" to OLD_PHONE.copy(songs = listOf(edit(BOOK_1 no 2, "another"))),
      )
      changes.forEach { (what, changed) ->
        runTest {
          val app = Leaving(this, tempdir())
          app.leave()
          app.data = changed.copy(metadata = METADATA.copy(createdAt = LATER))
          app.leaveAfterAMinute()
          withClue(what) { app.safetyCopy.restorable() shouldBe app.data }
        }
      }
    }

    // ---- never ----

    test("without a ready database nothing is asked or written; the first leaving after it is not held back") {
      runTest {
        val app = Leaving(this, tempdir()).apply { isReady = false }
        app.leave()
        app.exports shouldBe 0
        app.file.exists() shouldBe false

        app.isReady = true
        app.leave()
        app.copy() shouldBe OLD_PHONE
      }
    }

    test("an empty copy never takes the place of one with an edit, a favorite, a view or a tag of the user's own") {
      val only = mapOf(
        "an edit" to Backup(metadata = METADATA, songs = OLD_PHONE.songs),
        "a favorite" to Backup(metadata = METADATA, favorites = OLD_PHONE.favorites),
        "a view" to Backup(metadata = METADATA, history = OLD_PHONE.history),
        "a tag of the user's own, without songs" to Backup(metadata = METADATA, tags = listOf(tag("Empty"))),
      )
      only.forEach { (what, records) ->
        runTest {
          val app = Leaving(this, tempdir()).apply { data = records }
          app.leave()
          app.data = EMPTY
          app.leaveAfterAMinute()
          withClue(what) {
            app.copy() shouldBe records
            app.errors.shouldBeEmpty()
          }
        }
      }
    }

    test("pair: empty over empty, empty where there is no copy, and fewer records over more are written") {
      runTest {
        val app = Leaving(this, tempdir()).apply { data = EMPTY }
        app.leave()
        app.copy() shouldBe EMPTY

        val otherEmpty = EMPTY.copy(settings = mapOf("app-theme" to "light"))
        app.data = otherEmpty
        app.leaveAfterAMinute()
        app.copy() shouldBe otherEmpty

        app.data = OLD_PHONE
        app.leaveAfterAMinute()
        val one = Backup(metadata = METADATA, favorites = listOf(BOOK_1 no 1))
        app.data = one
        app.leaveAfterAMinute()
        app.copy() shouldBe one
      }
    }

    // ---- failures ----

    test("an export or a write that fails changes nothing and is recorded; the next leaving works") {
      val failures = mapOf<String, (Leaving) -> Unit>(
        "the export" to { it.onExport = { throw IOException("a verse of the user's song") } },
        "the disk" to { it.onWrite = { throw IOException("no space left") } },
      )
      failures.forEach { (what, fail) ->
        runTest {
          val app = Leaving(this, tempdir())
          app.leave()
          val before = app.file.bytes()
          app.data = MORE
          fail(app)
          app.leaveAfterAMinute()
          withClue(what) {
            app.file.bytes() shouldBe before
            app.errors shouldBe listOf("safety_copy_failed")
          }

          app.onExport = {}
          app.onWrite = {}
          app.leaveAfterAMinute()
          withClue(what) { app.copy() shouldBe MORE }
        }
      }
    }

    test("a cancelled export is not a failure, and does not end the later ones") {
      runTest {
        val app = Leaving(this, tempdir()).apply { onExport = { throw CancellationException("left the screen") } }
        app.leave()
        app.errors.shouldBeEmpty()

        app.onExport = {}
        app.leaveAfterAMinute()
        app.copy() shouldBe OLD_PHONE
      }
    }

    test("an export that has left something out replaces no copy, however large it is") {
      runTest {
        val app = Leaving(this, tempdir())
        app.leave()
        app.data = MORE
        app.isWhole = false
        app.leaveAfterAMinute()
        app.copy() shouldBe OLD_PHONE
        app.errors shouldBe listOf("safety_copy_not_replaced")

        app.isWhole = true
        app.leaveAfterAMinute()
        app.copy() shouldBe MORE
      }
    }

    test("pair: without a copy what could be exported is better than nothing") {
      runTest {
        val app = Leaving(this, tempdir()).apply { isWhole = false }
        app.leave()
        app.copy() shouldBe OLD_PHONE
      }
    }

    // ---- a copy that cannot be read whole ----

    test("it is kept aside before it gives way; the first one of a version stays") {
      val broken = mapOf("not a backup" to "just a text", "one bad record" to OLD_PHONE.toTextWithBadRecord())
      broken.forEach { (what, text) ->
        runTest {
          val app = Leaving(this, tempdir())
          app.file.writeText(text)
          app.leave()
          withClue(what) {
            app.aside.readText() shouldBe text
            app.copy() shouldBe OLD_PHONE
          }

          app.file.writeText("broken again")
          app.leaveAfterAMinute()
          withClue(what) {
            app.aside.readText() shouldBe text
            app.copy() shouldBe OLD_PHONE
          }
        }
      }
    }

    test("an empty copy does not take its place at all: nobody knows what it holds") {
      // EMPTY has no favorites to put a bad one among
      val oneBadFavorite = EMPTY.toText().replace("favorites: null", "favorites:\n- bookId: \"Book-1\"\n  number: 0")
      val broken = mapOf("not a backup" to "just a text", "one bad record" to oneBadFavorite)
      broken.forEach { (what, text) ->
        runTest {
          val app = Leaving(this, tempdir()).apply { data = EMPTY }
          app.file.writeText(text)
          app.leave()
          withClue(what) {
            app.file.readText() shouldBe text
            app.aside.exists() shouldBe false
          }
        }
      }
    }

    test("it cannot be kept aside: it stays where it is") {
      runTest {
        val app = Leaving(this, tempdir())
        app.file.writeText("just a text")
        app.onWrite = { if (it == app.aside) throw IOException("no space left") }
        app.leave()
        app.file.readText() shouldBe "just a text"
      }
    }

    // ---- for a startup without a database ----

    test("for a startup: no file and no backup in it are null, of a damaged one what can be read; the disk's refusal is thrown") {
      runTest {
        val app = Leaving(this, tempdir())
        app.safetyCopy.restorable() shouldBe null

        app.file.writeText("just a text")
        app.safetyCopy.restorable() shouldBe null

        app.file.writeText(OLD_PHONE.toTextWithBadRecord())
        app.safetyCopy.restorable()?.records() shouldBe OLD_PHONE.records()
        app.errors shouldBe List(2) { "safety_copy_unreadable" }

        app.file.delete()
        app.file.mkdir()
        shouldThrow<IOException> { app.safetyCopy.restorable() }
      }
    }
  })

private val LATER = LocalDateTime(2026, 3, 1, 12, 0)

private val MORE = OLD_PHONE.copy(favorites = OLD_PHONE.favorites.orEmpty() + (BOOK_1 no 7))

/** Everything that is there without the user having made anything. */
private val EMPTY = Backup(
  metadata = METADATA,
  tags = listOf(Tag(TagId.Predefined("built-in"), "Built-in", Color(9, 9, 9), songs = setOf(BOOK_1 no 4))),
  bookPreferences = OLD_PHONE.bookPreferences,
  settings = OLD_PHONE.settings,
)

/** One process of the app around the real [SafetyCopy]; its job is not the test's, so the endless wait for a leaving is not awaited. */
private class Leaving(private val test: TestScope, dir: File) {
  val file = File(dir, "user_data_safety_copy.yaml")
  val aside = File(dir, "user_data_safety_copy.unreadable-$VERSION.yaml")

  var data = OLD_PHONE
  var isWhole = true
  var isReady = true
  var onExport: () -> Unit = {}
  var onWrite: (File) -> Unit = {}

  var exports = 0
  val writes = mutableListOf<String>()
  val errors = mutableListOf<String?>()

  val safetyCopy = SafetyCopy(
    dir = dir,
    versionCode = VERSION,
    scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler)),
    isReady = { isReady },
    export = { onIncomplete ->
      exports++
      onExport()
      if (!isWhole) onIncomplete()
      data
    },
    telemetry = object : Telemetry by NoOpTelemetry {
      override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
        attributes shouldBe emptyMap()
        errors += message
      }
    },
    write = { target, bytes ->
      onWrite(target)
      writeDurably(target, bytes)
      writes += target.name
    },
  )

  fun copy(): Backup? = file.backup()

  fun leave() {
    safetyCopy.onLeave()
    test.runCurrent()
  }

  fun leaveAfterAMinute() {
    test.advanceTimeBy(SafetyCopy.INTERVAL)
    leave()
  }
}
