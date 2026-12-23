package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.BookPreference
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.datetime.LocalDateTime
import java.io.IOException
import kotlin.concurrent.thread

/**
 * The ways around L1 (`PendingRestoreTest`) found in stage 17.1 and closed by the decisions O-17.2-1..3 of the step
 * file, what a killed process, a second pass at the same time or a second copy do to the files, and the findings F1-F3
 * of the adversarial re-check (17.5).
 */
class PendingRestoreSafetyTest :
  FunSpec({

    val newerCopy = OLD_PHONE.copy(favorites = listOf(BOOK_1 no 4, BOOK_2 no 5))

    // ---- O-17.2-1: a file nobody has compared with the database is not applied ----

    test("prepare has failed on a file of 3.8.1: this launch does not apply it, the next one decides") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.own = Backup(favorites = listOf(BOOK_1 no 1))
      phone.onExportOwn = { throw IOException("database is not open") }

      phone.launchApp()
      assertSoftly {
        phone.restored.map { it.records() }.shouldBeEmpty()
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
        phone.errors shouldBe listOf("pending_restore_failed")
        phone.stages shouldBe listOf("prepare")
      }

      phone.onExportOwn = {}
      phone.launchApp()
      assertSoftly {
        phone.restored.map { it.records() }.shouldBeEmpty()
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
      }
    }

    test("pair: a copy accepted by this version needs no prepare") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.app().apply()
      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
    }

    // ---- O-17.2-2: a newer copy wins, an older one stays on the disk and never comes back ----

    test("a newer copy came after an unreadable one: the next version does not bring the older one back") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      phone.accept(OLD_PHONE)
      phone.launchApp(phone.appThatCannotRead(VERSION))

      phone.accept(newerCopy)
      phone.launchApp()
      repeat(2) { phone.launchApp(phone.app(version = VERSION + 1)) }

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(newerCopy.records())
        phone.pending.exists() shouldBe false
        withClue("the older copy is still on the disk") { phone.keeps(OLD_PHONE) shouldBe true }
      }
    }

    test("two unreadable copies: the older one is not overwritten, the next version applies the newer one only") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      listOf(OLD_PHONE, newerCopy).forEach {
        phone.accept(it)
        phone.launchApp(phone.appThatCannotRead(VERSION))
      }
      assertSoftly {
        phone.unreadable(VERSION).bytes() shouldBe newerCopy.toBytes().toList()
        phone.keeps(OLD_PHONE) shouldBe true
      }

      repeat(2) { phone.launchApp(phone.app(version = VERSION + 1)) }
      phone.restored.map { it.records() } shouldBe listOf(newerCopy.records())
    }

    test("a newer copy came over one that is not applied yet: the newer one is applied, the older one is kept") {
      val phone = Phone(tempdir())
      phone.accept(OLD_PHONE)
      phone.accept(newerCopy)
      assertSoftly {
        phone.pending.bytes() shouldBe newerCopy.toBytes().toList()
        phone.original.bytes() shouldBe newerCopy.toBytes().toList()
        phone.keeps(OLD_PHONE) shouldBe true
      }

      phone.installed += setOf(BOOK_1, BOOK_2)
      phone.launchApp()
      repeat(2) { phone.launchApp(phone.app(version = VERSION + 1)) }
      phone.restored.map { it.records() } shouldBe listOf(newerCopy.records())
    }

    test("a newer copy came over the rest of an older one: neither the rest nor its original is overwritten") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.launchApp()
      val rest = phone.pending.bytes()

      phone.accept(newerCopy)

      assertSoftly {
        phone.pending.bytes() shouldBe newerCopy.toBytes().toList()
        withClue("the rest") { (rest in phone.files().values) shouldBe true }
        withClue("the original") { phone.keeps(OLD_PHONE) shouldBe true }
      }
    }

    test("a pending file the disk does not give back does not stand in the way of a newer copy, and is not deleted") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      phone.accept(OLD_PHONE)
      phone.pending.delete()
      phone.pending.mkdir()

      phone.accept(newerCopy)
      withClue("two files and the folder that was in the way") { phone.files().count { it.value == null } shouldBe 1 }
      phone.launchApp()

      phone.restored.map { it.records() } shouldBe listOf(newerCopy.records())
    }

    test("pair: the same copy came twice - nothing is put aside") {
      val phone = Phone(tempdir())
      repeat(2) { phone.accept(OLD_PHONE) }
      phone.files().keys shouldContainExactlyInAnyOrder listOf(phone.pending.name, phone.original.name)
    }

    // ---- O-17.2-3 ----

    test("a view of the same song at another time is not a trace of the file: it is applied, once") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.own = Backup(history = listOf(VIEW_1.copy(accessTimestamp = LocalDateTime(2026, 12, 23, 9, 0))))

      repeat(2) { phone.launchApp() }

      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
    }

    // ---- F2: settings leave no trace, so there is nothing to look for ----

    val settingsOfBook1 = Backup(
      metadata = METADATA,
      favorites = listOf(BOOK_2 no 1),
      bookPreferences = listOf(BookPreference(BOOK_1, 9), BookPreference(BOOK_2, 4)),
      settings = mapOf("app-theme" to "dark"),
    )

    test("a file of 3.8.1 with only settings for the installed books: 3.8.1 has applied them, they do not come again") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(settingsOfBook1)

      repeat(2) { phone.launchApp() }

      assertSoftly {
        phone.restored.map { it.records() }.shouldBeEmpty()
        phone.pending.backup()?.records() shouldBe
          Backup(favorites = listOf(BOOK_2 no 1), bookPreferences = listOf(BookPreference(BOOK_2, 4))).records()
        phone.original.bytes() shouldBe settingsOfBook1.toBytes().toList()
        phone.errors.shouldBeEmpty()
      }
    }

    test("pair: no books installed - 3.8.1 has applied nothing, the settings come with the first book") {
      val phone = Phone(tempdir())
      phone.leaveFileOf381(settingsOfBook1)
      val app = phone.launchApp()
      phone.pending.bytes() shouldBe settingsOfBook1.toBytes().toList()

      phone.installed += BOOK_1
      app.apply()

      phone.restored.map { it.records() } shouldBe listOf(
        Backup(bookPreferences = listOf(BookPreference(BOOK_1, 9)), settings = mapOf("app-theme" to "dark")).records(),
      )
    }

    // ---- F3: a file that overflows the stack of the parser ----

    listOf<Pair<String, (Phone, ByteArray) -> Unit>>(
      "accepted by this version" to { phone, bytes -> phone.app().accept(bytes) },
      "left by 3.8.1" to { phone, bytes -> phone.pending.writeBytes(bytes) },
    ).forEach { (origin, arrive) ->
      test("a file nested too deeply for the parser ($origin) is an unreadable file, not a crash at every launch") {
        val phone = Phone(tempdir(), setOf(BOOK_1))
        val nested = "[".repeat(NESTING).toByteArray()
        arrive(phone, nested)

        repeat(2) { shouldNotThrowAny { phone.launchApp() } }

        assertSoftly {
          phone.errors shouldBe listOf("pending_restore_unreadable")
          phone.unreadable(VERSION).bytes() shouldBe nested.toList()
          phone.pending.exists() shouldBe false
          phone.restored.shouldBeEmpty()
        }
      }
    }

    test("pair: any other Error says nothing about the file - it gets out, the file stays") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)

      shouldThrow<Killed> { phone.launchApp(phone.appThatCannotRead(VERSION, error = Killed())) }

      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
      phone.errors.shouldBeEmpty()
    }

    // ---- F1: the rest is on the disk before the restore ----

    test("no space for the rest: the part is not restored, however many launches; with space again - once") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)

      repeat(3) { phone.launchApp(phone.appWithFullDisk()) }
      assertSoftly {
        phone.restored.map { it.records() }.shouldBeEmpty()
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
        phone.errors shouldBe List(3) { "pending_restore_failed" }
        phone.stages shouldBe List(3) { "apply" }
      }

      repeat(2) { phone.launchApp() }
      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
      }
    }

    test("pair: nothing is left to write - a full disk does not stop the restore") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      phone.accept(OLD_PHONE)

      repeat(2) { phone.launchApp(phone.appWithFullDisk()) }

      phone.restored.map { it.records() } shouldBe listOf(OLD_PHONE.records())
      phone.pending.exists() shouldBe false
    }

    test("a refused restore leaves no staged rest behind") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestore = {
        withClue("the rest is staged before the restore") {
          phone.stagedRest.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        }
        error("refused")
      }

      phone.launchApp()

      phone.errors shouldBe listOf("pending_restore_refused")
      phone.files().keys shouldContainExactlyInAnyOrder listOf(phone.pending.name, phone.original.name)
    }

    test("killed anywhere while the rest is being staged: the part is restored once") {
      val points = killAtEveryWrite(
        phone = { Phone(tempdir(), setOf(BOOK_1)).apply { accept(OLD_PHONE) } },
        act = { it.apply() },
      ) { phone, point ->
        repeat(2) { phone.launchApp() }
        withClue("killed at $point") {
          assertSoftly {
            phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
            phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
            phone.files().keys shouldContainExactlyInAnyOrder listOf(phone.pending.name, phone.original.name)
          }
        }
      }
      points shouldBeGreaterThanOrEqual 2
    }

    // The staged rest looks the same whether the commit has happened or not, so it is never taken for a proof of it.

    test("killed before the commit, the rest is staged: nothing is lost, also when a book gets installed meanwhile") {
      listOf(setOf(BOOK_1) to PART_OF_BOOK_1, setOf(BOOK_2) to OLD_PHONE).forEach { (installedLater, expected) ->
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.accept(OLD_PHONE)
        phone.onRestore = { throw Killed() }
        shouldThrow<Killed> { phone.app().apply() }
        withClue("the state under test") { phone.stagedRest.exists() shouldBe true }

        phone.onRestore = {}
        phone.installed += installedLater
        repeat(2) { phone.launchApp() }

        withClue("then installed: $installedLater") {
          assertSoftly {
            phone.restored.map { it.records() } shouldBe listOf(expected.records())
            phone.stagedRest.exists() shouldBe false
          }
        }
      }
    }

    test("killed between the commit and the rename: the part comes once more and no more, nothing is lost") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestored = { throw Killed() }
      shouldThrow<Killed> { phone.app().apply() }
      withClue("the state under test") {
        phone.stagedRest.exists() shouldBe true
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }

      phone.onRestored = {}
      repeat(3) { phone.launchApp() }

      assertSoftly {
        phone.restored.map { it.records() } shouldBe List(2) { PART_OF_BOOK_1.records() }
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        phone.stagedRest.exists() shouldBe false
      }
    }

    test("a newer copy came after such a kill: the staged rest of the older one does not get over it") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestored = { throw Killed() }
      shouldThrow<Killed> { phone.app().apply() }
      phone.onRestored = {}
      phone.restored.clear()

      phone.accept(newerCopy)
      phone.installed += BOOK_2
      repeat(2) { phone.launchApp() }

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(newerCopy.records())
        phone.pending.exists() shouldBe false
        phone.stagedRest.exists() shouldBe false
      }
    }

    // ---- errors are seen ----

    test("a refused restore names the section, and nothing but the section") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestore = { throw BackupRestoreRefused("tags", "Backup restore failed (tags): Mine") }

      phone.launchApp()

      phone.errors shouldBe listOf("pending_restore_refused")
      phone.stages shouldBe listOf("tags")
    }

    // ---- a killed process ----

    test("killed anywhere in prepare: a file of 3.8.1 that has been applied is not applied again, nor thrown away") {
      val points = killAtEveryWrite(
        phone = {
          Phone(tempdir(), setOf(BOOK_1)).apply {
            leaveFileOf381(OLD_PHONE)
            own = Backup(favorites = listOf(BOOK_1 no 1))
          }
        },
        act = { it.prepare() },
      ) { phone, point ->
        withClue("right after the kill at $point") { phone.keeps(OLD_PHONE) shouldBe true }
        repeat(2) { phone.launchApp() }
        withClue("killed at $point") {
          assertSoftly {
            phone.restored.map { it.records() }.shouldBeEmpty()
            phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
            phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
            phone.errors.shouldBeEmpty()
          }
        }
      }
      points shouldBeGreaterThanOrEqual 4
    }

    test("pair: killed anywhere in prepare, a file of 3.8.1 that has not been applied is applied once") {
      val points = killAtEveryWrite(
        phone = { Phone(tempdir(), setOf(BOOK_1)).apply { leaveFileOf381(OLD_PHONE) } },
        act = { it.prepare() },
      ) { phone, point ->
        repeat(2) { phone.launchApp() }
        withClue("killed at $point") {
          assertSoftly {
            phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
            phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
            phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
          }
        }
      }
      points shouldBeGreaterThanOrEqual 2
    }

    // "Mine" is on the phone (Book-1's part has been applied), so a second comparison would take Book-2's part for
    // applied, too, and throw it away.
    test("prepare was cut off after the file became the rest: a book installed since then still gets its part") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.own = Backup(tags = listOf(tag("Mine", BOOK_1 no 1)))
      runCatching { phone.appKilledAt(REST_IS_WRITTEN).prepare() }
      withClue("the state under test") { phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records() }

      phone.installed += BOOK_2
      phone.launchApp()

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(REST_OF_BOOK_2.records())
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    test("killed anywhere while a newer copy is accepted: one of the two is applied, once, and no copy is lost") {
      val points = killAtEveryWrite(
        phone = { Phone(tempdir()).apply { accept(OLD_PHONE) } },
        act = { it.accept(newerCopy.toBytes()) },
      ) { phone, point ->
        val newerIsIn = phone.pending.bytes() == newerCopy.toBytes().toList()
        withClue("killed at $point") {
          phone.keeps(OLD_PHONE) shouldBe true
          phone.installed += setOf(BOOK_1, BOOK_2)
          phone.launchApp()
          repeat(2) { phone.launchApp(phone.app(version = VERSION + 1)) }
          phone.restored.map { it.records() } shouldBe listOf((if (newerIsIn) newerCopy else OLD_PHONE).records())
        }
      }
      points shouldBeGreaterThanOrEqual 4
    }

    test("killed anywhere while a newer copy replaces an unreadable one: the older one does not come back over it") {
      val points = killAtEveryWrite(
        phone = {
          Phone(tempdir(), setOf(BOOK_1, BOOK_2)).apply {
            accept(OLD_PHONE)
            launchApp(appThatCannotRead(VERSION))
          }
        },
        act = { it.accept(newerCopy.toBytes()) },
      ) { phone, point ->
        val newerIsIn = phone.pending.bytes() == newerCopy.toBytes().toList()
        withClue("killed at $point") {
          phone.launchApp()
          repeat(2) { phone.launchApp(phone.app(version = VERSION + 1)) }
          phone.restored.map { it.records() } shouldBe listOf((if (newerIsIn) newerCopy else OLD_PHONE).records())
          phone.keeps(OLD_PHONE) shouldBe true
        }
      }
      points shouldBeGreaterThanOrEqual 2
    }

    // ---- at the same time ----

    test("two passes at once: the part is restored once") {
      runTest {
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.accept(OLD_PHONE)
        val commit = CompletableDeferred<Unit>()
        phone.onRestore = { commit.await() }

        val passes = List(2) { launch { phone.app().apply() } }
        repeat(5) { yield() }
        commit.complete(Unit)
        passes.forEach { it.join() }

        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
      }
    }

    test("a newer copy comes during a pass: the rest of the older one does not overwrite it") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      lateinit var arrival: Thread
      phone.onRestore = {
        arrival = thread { phone.accept(newerCopy) }
        arrival.join(WAIT_MS) // returns at once if nothing holds the newer copy back
      }

      phone.app().apply()
      arrival.join()

      phone.pending.bytes() shouldBe newerCopy.toBytes().toList()
    }

    test("a pass cancelled between the commit and the file still writes the file") {
      runTest {
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.accept(OLD_PHONE)
        val pass = launch { phone.app().apply() }
        // After the commit Room resumes its caller through a dispatcher: a cancelled caller is stopped right there.
        phone.onRestored = {
          pass.cancel()
          yield()
        }

        pass.join()

        assertSoftly {
          phone.restored.size shouldBe 1
          phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
          phone.errors.shouldBeEmpty()
        }
      }
    }
  })

/** For [Phone.appKilledAt] in prepare: the copy is staged (0, 1), then the file becomes the rest (2, 3). */
private const val REST_IS_WRITTEN = 3
private const val WAIT_MS = 300L

/** Opening brackets, one inside another: enough to overflow the stack of any thread. */
private const val NESTING = 200_000
