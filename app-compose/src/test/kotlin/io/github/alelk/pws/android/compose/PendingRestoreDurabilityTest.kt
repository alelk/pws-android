package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.io.IOException

/**
 * R23A-12 of plan 2026-12-23: with `synchronous=NORMAL` a power cut takes back the last commits, and the file forced to the disk stays.
 * A record may leave the pending file only when its commit is on the disk. That `makeCommitsDurable` does that is
 * `MakeCommitsDurableTest` in pws-core.
 */
class PendingRestoreDurabilityTest :
  FunSpec({

    /** Every way in which the pending file loses records because the database has them. */
    fun phones(): Map<String, Phone> = mapOf(
      "a pass with a rest" to Phone(tempdir(), setOf(BOOK_1)).apply { accept(OLD_PHONE) },
      "a pass without a rest" to Phone(tempdir(), setOf(BOOK_1, BOOK_2)).apply { accept(OLD_PHONE) },
      "a file of 3.8.1 becomes the rest" to Phone(tempdir(), setOf(BOOK_1)).apply {
        leaveFileOf381(OLD_PHONE)
        own = PART_OF_BOOK_1
      },
      "a file of 3.8.1 has nothing left" to Phone(tempdir(), setOf(BOOK_1, BOOK_2)).apply {
        leaveFileOf381(OLD_PHONE)
        own = OLD_PHONE
      },
    )

    test("the commit is made durable after the restore and before the pending file loses anything") {
      phones().forEach { (what, phone) ->
        val seen = mutableListOf<Pair<List<Byte>?, Int>>()
        phone.onMakeDurable = { seen += phone.pending.bytes() to phone.restored.size }
        phone.launchApp()
        withClue(what) {
          assertSoftly {
            seen shouldBe listOf(OLD_PHONE.toBytes().toList() to phone.restored.size)
            phone.pending.bytes() shouldBe if (BOOK_2 in phone.installed) null else REST_OF_BOOK_2.toBytes().toList()
            phone.errors.shouldBeEmpty()
          }
        }
      }
    }

    test("it cannot be made durable: the file stays whole, the error is recorded, the next launch settles it") {
      phones().forEach { (what, phone) ->
        phone.onMakeDurable = { throw IOException("the disk is busy") }
        phone.launchApp()
        withClue(what) {
          assertSoftly {
            phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
            phone.errors shouldBe listOf("pending_restore_failed")
          }
          phone.onMakeDurable = {}
          phone.launchApp()
          phone.pending.backup()?.records() shouldBe if (BOOK_2 in phone.installed) null else REST_OF_BOOK_2.records()
        }
      }
    }

    test("pair: nothing has been committed, or the file loses nothing - it is not asked for") {
      val refused = Phone(tempdir(), setOf(BOOK_1)).apply {
        accept(OLD_PHONE)
        onRestore = { error("refused") }
      }
      val notApplied = Phone(tempdir(), setOf(BOOK_1)).apply {
        leaveFileOf381(REST_OF_BOOK_2)
        own = Backup(favorites = listOf(BOOK_1 no 7))
      }
      listOf(refused, notApplied, Phone(tempdir(), setOf(BOOK_1))).forEach { phone ->
        phone.onMakeDurable = { error("must not be asked") }
        phone.launchApp()
        phone.errors shouldBe if (phone === refused) listOf("pending_restore_refused") else emptyList()
      }
    }
  })
