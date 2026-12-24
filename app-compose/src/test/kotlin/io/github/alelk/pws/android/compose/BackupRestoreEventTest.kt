package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.telemetry.TelemetryPrivacy
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe

/**
 * The event `backup_restore` (step 19.5 of plan 2026-12-23): a loss is always counted, and the event carries only numbers and
 * words of a closed list. The `Phone` checks the name of every event it gets.
 */
class BackupRestoreEventTest :
  FunSpec({

    fun event(source: String, result: String, found: Int, migrated: Int, skipped: Int, pending: Int): Map<String, Any?> = mapOf(
      "source" to source,
      "result" to result,
      "items_found" to found,
      "items_migrated" to migrated,
      "items_skipped" to skipped,
      "items_pending" to pending,
    )

    val part = PART_OF_BOOK_1.recordCount()
    val rest = REST_OF_BOOK_2.recordCount()

    test("floor: the example has records of every kind in both halves") {
      part shouldBe 8
      rest shouldBe 6
    }

    test("a pass of the pending file, then one that has nothing to apply") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      repeat(3) { phone.launchApp() }
      phone.events shouldBe listOf(event("cloud", "ok", found = part + rest, migrated = part, skipped = 0, pending = rest))
    }

    test("a manual import") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.import(OLD_PHONE)
      phone.events shouldBe listOf(event("file", "ok", found = part + rest, migrated = part, skipped = 0, pending = rest))
    }

    test("records that cannot be read and records whose song is not in the installed book are both skipped") {
      listOf<Pair<String, suspend (Phone, String) -> Unit>>(
        "cloud" to { phone, text ->
          phone.app().accept(text.toByteArray())
          phone.launchApp()
        },
        "file" to { phone, text -> phone.app().import(text) },
      ).forEach { (source, bring) ->
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.report = { foundWhole(it).copy(favorites = 0, themeRestored = false) }
        bring(phone, OLD_PHONE.toTextWithBadRecord())
        phone.events shouldBe
          listOf(event(source, "skipped", found = part + rest + 1, migrated = part - 3, skipped = 4, pending = rest))
      }
    }

    test("what stops a pass has a word of its own, without numbers") {
      fun stopped(result: String) = listOf(mapOf("source" to "cloud", "result" to result))

      val refused = Phone(tempdir(), setOf(BOOK_1)).apply { onRestore = { error("refused") } }
      refused.accept(OLD_PHONE)
      refused.launchApp()
      refused.events shouldBe stopped("refused")

      val fullDisk = Phone(tempdir(), setOf(BOOK_1))
      fullDisk.accept(OLD_PHONE)
      fullDisk.launchApp(fullDisk.appWithFullDisk())
      fullDisk.events shouldBe stopped("failed")

      val unreadable = Phone(tempdir(), setOf(BOOK_1))
      unreadable.app().accept("just a text".toByteArray())
      repeat(2) { unreadable.launchApp() }
      unreadable.events shouldBe stopped("unreadable")
    }

    test("nothing to apply - no event") {
      val phone = Phone(tempdir())
      phone.launchApp()
      phone.accept(OLD_PHONE)
      phone.launchApp()
      phone.events.shouldBeEmpty()
    }

    test("the event gets through the privacy filter whole, and has nothing but numbers and known words") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.import(OLD_PHONE)
      phone.onRestore = { throw BackupRestoreRefused("tags", "Mine: my edit") }
      runCatching { phone.import(OLD_PHONE) }
      runCatching { phone.app().import("my edit") }

      phone.events.shouldNotBeEmpty()
      TelemetryPrivacy.isKnownEvent("backup_restore") shouldBe true
      phone.events.forEach { event ->
        withClue(event) {
          TelemetryPrivacy.sanitize(event) shouldBe event
          event.values.filterNot { it is Int || it in WORDS }.shouldBeEmpty()
        }
      }
    }
  })

private val WORDS = setOf("cloud", "file", "ok", "skipped", "refused", "unreadable", "failed")
