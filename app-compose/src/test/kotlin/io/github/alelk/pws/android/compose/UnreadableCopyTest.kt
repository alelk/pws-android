package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe

/**
 * R23A-4 of plan 2026-12-23: a copy that this version cannot read waits for a version that can. Only a newer whole copy from the cloud
 * takes its place; what an import has left to wait is not one. That a newer copy does take it is `PendingRestoreSafetyTest`.
 */
class UnreadableCopyTest :
  FunSpec({

    /** What an import brings for Book-2, which is not here; the text of Book-2/3 is not the one of [OLD_PHONE]. */
    val imported = Backup(metadata = METADATA, songs = listOf(edit(BOOK_2 no 3, "from the file")), favorites = listOf(BOOK_2 no 6))

    /** Book-1 is installed, [OLD_PHONE] came and could not be read. */
    suspend fun phoneWithUnreadable() = Phone(tempdir(), setOf(BOOK_1)).apply {
      accept(OLD_PHONE)
      launchApp(appThatCannotRead(VERSION))
      withClue("the state under test") { unreadable(VERSION).bytes() shouldBe OLD_PHONE.toBytes().toList() }
    }

    val bringings = mapOf<String, suspend (Phone) -> Unit>(
      "an import" to { it.import(imported) },
      "records of an old database" to { it.app().add(imported, newWins = false) },
    )
    bringings.forEach { (what, bring) ->
      test("$what leaves a remainder next to it: the copy stays, the next version applies both, each once, the newer text wins") {
        val phone = phoneWithUnreadable()
        bring(phone)
        repeat(2) { phone.launchApp() }
        assertSoftly {
          phone.unreadable(VERSION).bytes() shouldBe OLD_PHONE.toBytes().toList()
          phone.pending.backup()?.records() shouldBe imported.records()
          phone.restored.shouldBeEmpty()
        }

        repeat(2) { phone.launchApp(phone.app(VERSION + 1)) }
        assertSoftly {
          phone.unreadable(VERSION).exists() shouldBe false
          phone.keeps(OLD_PHONE) shouldBe true
          phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
        }

        phone.installed += BOOK_2
        repeat(2) { phone.launchApp(phone.app(VERSION + 1)) }
        val second = REST_OF_BOOK_2.copy(songs = imported.songs, favorites = listOf(BOOK_2 no 1, BOOK_2 no 6))
        assertSoftly {
          phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), second.records())
          phone.pending.exists() shouldBe false
        }
      }
    }

    test("the next version cannot read either: nothing is lost or overwritten, the one after it applies both") {
      val phone = phoneWithUnreadable()
      phone.import(imported)

      repeat(2) { phone.launchApp(phone.appThatCannotRead(VERSION + 1)) }
      assertSoftly {
        phone.unreadable(VERSION).exists() shouldBe false
        phone.unreadable(VERSION + 1).bytes() shouldBe OLD_PHONE.toBytes().toList()
        phone.unreadable(VERSION + 1, copy = 2).backup()?.records() shouldBe imported.records()
        phone.restored.shouldBeEmpty()
      }

      phone.installed += BOOK_2
      repeat(2) { phone.launchApp(phone.app(VERSION + 2)) }
      assertSoftly {
        phone.restored.size shouldBe 1
        phone.restored.single().songs?.first { it.number == BOOK_2 no 3 }?.lyric shouldBe "from the file"
        phone.restored.single().records() shouldContainAll listOf("favorite Book-1/3", "favorite Book-2/1", "favorite Book-2/6")
      }
    }

    test("a newer copy comes from the cloud over both: only it is applied, the others stay on the disk") {
      val phone = phoneWithUnreadable()
      phone.import(imported)
      val newer = Backup(metadata = METADATA, favorites = listOf(BOOK_1 no 6))
      phone.accept(newer)

      repeat(2) { phone.launchApp(phone.app(VERSION + 1)) }
      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(newer.records())
        phone.unreadable(VERSION).exists() shouldBe false
        phone.keeps(OLD_PHONE) shouldBe true
      }
    }

    test("killed anywhere while such a copy is accepted: either it alone is applied, or everything that was there") {
      val newer = Backup(metadata = METADATA, favorites = listOf(BOOK_1 no 6))
      var isIn = 0
      val points = killAtEveryWrite(
        phone = { phoneWithUnreadable().apply { import(imported) } },
        act = { it.accept(newer.toBytes()) },
      ) { phone, point ->
        val newerIsIn = phone.pending.bytes() == newer.toBytes().toList()
        if (newerIsIn) isIn++
        repeat(2) { phone.launchApp(phone.app(VERSION + 1)) }
        withClue("killed at $point") {
          assertSoftly {
            phone.restored.map { it.records() } shouldBe listOf((if (newerIsIn) newer else PART_OF_BOOK_1).records())
            phone.pending.backup()?.favorites shouldBe if (newerIsIn) null else listOf(BOOK_2 no 6, BOOK_2 no 1)
            phone.keeps(OLD_PHONE) shouldBe true
          }
        }
      }
      points shouldBeGreaterThanOrEqual 6
      isIn shouldBeGreaterThanOrEqual 2
    }

    test("killed anywhere while the next version joins the two: each record is applied once") {
      val points = killAtEveryWrite(
        phone = {
          phoneWithUnreadable().apply {
            import(imported)
            unreadable(VERSION).renameTo(unreadable(VERSION - 1)) // [Phone.appKilledAt] is the next version
          }
        },
        act = { it.prepare() },
      ) { phone, point ->
        repeat(2) { phone.launchApp() }
        withClue("killed at $point") {
          phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
          phone.pending.backup()?.favorites?.toSet() shouldBe setOf(BOOK_2 no 1, BOOK_2 no 6)
        }
      }
      points shouldBeGreaterThanOrEqual 2
    }
  })
