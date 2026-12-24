@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.alelk.pws.android.compose

import android.content.SharedPreferences
import io.github.alelk.pws.android.compose.architecture.scanFiles
import io.github.alelk.pws.database.DatabaseFailure
import io.github.alelk.pws.database.DatabaseOpening
import io.github.alelk.pws.database.LegacyMigrationOutcome
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.lang.reflect.Proxy
import kotlin.time.Duration.Companion.minutes

/**
 * The startup of the app (plan 2026-12-23, steps 20.3 and 20.5): its order, what a launch without a database does, and "start afresh".
 *
 * The mine: the database is opened - and its file created - before the safety copy is handed over, and the loss is never noticed;
 * a launch without a database lets the migration, the gate or the cloud copy go on as if it were empty; "start afresh" moves the database
 * away before the copy is handed over, or does it when nobody has asked for it any more.
 */
class DatabaseStartupTest :
  FunSpec({

    // ---- the order ----

    test("a database is there: opened, then the pending copy, the flavor's tasks and the migration, then the gate") {
      runTest {
        val app = App(this, databaseExists = true)
        app.launch()
        app.steps shouldBe listOf("open", "prepare", "flavor", "migrate")
        app.startup.state.value shouldBe DatabaseState.Ready
        app.gate.isCompleted shouldBe true
      }
    }

    test("no database and a safety copy: the copy is handed over before the opening") {
      runTest {
        val app = App(this, databaseExists = false, safetyCopy = { OLD_PHONE })
        app.launch()
        app.steps shouldBe listOf("restore later", "open", "prepare", "flavor", "migrate")
        app.handedOver.single() shouldBeSameInstanceAs OLD_PHONE
      }
    }

    test("pair: with a database the safety copy is not even read; without a copy the app starts clean") {
      runTest {
        val withDatabase = App(this, databaseExists = true, safetyCopy = { error("must not be read") })
        val clean = App(this, databaseExists = false)
        listOf(withDatabase, clean).forEach { app ->
          app.launch()
          app.steps shouldBe listOf("open", "prepare", "flavor", "migrate")
        }
      }
    }

    test("a copy that cannot be read or handed over now: the database is not opened, so the next attempt still sees that it is not there") {
      runTest {
        val unread = App(this, databaseExists = false, safetyCopy = { throw IOException("later") })
        val notTaken = App(this, databaseExists = false, safetyCopy = { OLD_PHONE }).apply { onRestoreLater = { throw IOException("no space left") } }
        listOf(unread, notTaken).forEach { app ->
          app.launch()
          app.steps.filter { it != "restore later" }.shouldBeEmpty()
          app.startup.state.value shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 1)
        }

        notTaken.onRestoreLater = {}
        notTaken.launch()
        notTaken.steps shouldBe listOf("restore later", "restore later", "open", "prepare", "flavor", "migrate")
      }
    }

    test("what the migration has brought is applied before the first screen and the gate, also when the file stays") {
      runTest {
        val results = listOf(LegacyMigrationOutcome.Result.COMPLETE, LegacyMigrationOutcome.Result.PARTIAL_RETRY, LegacyMigrationOutcome.Result.FAILED_RETRY)
        results.forEach { result ->
          val app = App(this).apply { migrated = listOf(LegacyMigrationOutcome("pws.3.0.0.db", result, report = null, attempt = 1, durationMs = 1)) }
          var before: Pair<DatabaseState, Boolean>? = null
          app.onApply = { before = app.startup.state.value to app.gate.isCompleted }
          app.launch()
          withClue(result) {
            app.steps shouldBe listOf("open", "prepare", "flavor", "migrate", "apply")
            before shouldBe (DatabaseState.Opening to false)
            app.startup.state.value shouldBe DatabaseState.Ready
          }
        }
      }
    }

    test("the first screen and the gate wait for the whole startup") {
      runTest {
        val migration = CompletableDeferred<Unit>()
        val app = App(this).apply { onMigrate = { migration.await() } }
        app.launch()
        app.startup.state.value shouldBe DatabaseState.Opening
        app.gate.isCompleted shouldBe false

        migration.complete(Unit)
        runCurrent()
        app.startup.state.value shouldBe DatabaseState.Ready
        app.gate.isCompleted shouldBe true
      }
    }

    test("a migration or a flavor's task that throws does not keep the app on the loading screen") {
      runTest {
        val migration = App(this).apply { onMigrate = { throw IOException("migration") } }
        val flavor = App(this).apply { onFlavorTasks = { throw IOException("flavor") } }
        listOf(migration, flavor).forEach { it.launch() }
        assertSoftly {
          migration.uncaught.map { it.message } shouldBe listOf("migration")
          flavor.errors shouldBe listOf("flavor_startup_failed")
          flavor.steps.last() shouldBe "migrate"
          listOf(migration, flavor).forEach {
            it.startup.state.value shouldBe DatabaseState.Ready
            it.gate.isCompleted shouldBe true
          }
        }
      }
    }

    // ---- the database does not open ----

    test("whatever the reason: nothing after the opening runs, the gate stays closed, the state has the reason") {
      runTest {
        DatabaseFailure.entries.forEach { reason ->
          val app = App(this).apply { opening = { failed(reason) } }
          app.launch()
          withClue(reason) {
            app.steps shouldBe listOf("open")
            app.gate.isCompleted shouldBe false
            app.failure.reason shouldBe reason
            app.failure.failedLaunches shouldBe 1
            app.uncaught.shouldBeEmpty()
          }
        }
      }
    }

    test("try again is the same startup, and after Ready it does nothing") {
      runTest {
        val app = App(this).apply { opening = { failed(DatabaseFailure.KeyUnavailable) } }
        app.launch()
        app.opening = { DatabaseOpening.Ready("database") }
        repeat(2) { app.launch() }
        app.steps shouldBe listOf("open", "open", "prepare", "flavor", "migrate")
        app.startup.state.value shouldBe DatabaseState.Ready
        app.gate.isCompleted shouldBe true
      }
    }

    test("an Error of the opening is kept for the screen and gets out") {
      runTest {
        val error = UnsatisfiedLinkError("no sqlcipher")
        val app = App(this).apply { opening = { throw error } }
        app.launch()
        app.startup.state.value.shouldBeInstanceOf<DatabaseState.Broken>().error shouldBeSameInstanceAs error
        app.uncaught shouldBe listOf<Throwable>(error)
        app.gate.isCompleted shouldBe false
      }
    }

    // ---- the counter and the event ----

    test("failed launches are counted across launches, once each; Ready starts from zero") {
      runTest {
        val counter = SharedPrefsFailedLaunches(prefs())
        suspend fun launch(opening: DatabaseOpening<*>, attempts: Int = 1) = App(this, failedLaunches = counter)
          .apply { this.opening = { opening } }.apply { repeat(attempts) { launch() } }.apply { see() }.startup.state.value
          .let { (it as? DatabaseState.Failed)?.copy(startAfresh = null) ?: it }

        val noKey = failed(DatabaseFailure.KeyUnavailable)
        launch(noKey) shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 1)
        launch(noKey, attempts = 3) shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 2)
        launch(noKey) shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 3)
        launch(DatabaseOpening.Ready("database")) shouldBe DatabaseState.Ready
        launch(noKey) shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 1)
      }
    }

    test("a launch whose failure nobody has seen is not counted; one that is seen many times is counted once") {
      runTest {
        val counter = SharedPrefsFailedLaunches(prefs())
        fun process() = App(this, failedLaunches = counter).apply { opening = { failed(DatabaseFailure.KeyUnavailable) } }.apply { launch() }

        repeat(5) { process().failure.failedLaunches shouldBe 1 }
        process().apply {
          repeat(3) { see() }
          launch()
          see()
          failure.failedLaunches shouldBe 1
        }
        process().failure.failedLaunches shouldBe 2
        counter.count() shouldBe 1
      }
    }

    test("seen too late, when the database is open already: not counted") {
      runTest {
        val counter = SharedPrefsFailedLaunches(prefs())
        val app = App(this, failedLaunches = counter)
        app.launch()
        app.see()
        counter.count() shouldBe 0
      }
    }

    // ---- "start afresh" ----

    test("it is offered at once when the failure is final, from the third launch when it may pass, never when the disk is full") {
      runTest {
        fun offered(reason: DatabaseFailure): List<Boolean> {
          val counter = SharedPrefsFailedLaunches(prefs())
          return List(4) {
            App(this, failedLaunches = counter).apply { opening = { failed(reason) } }.apply { launch() }.apply { see() }.failure.startAfresh != null
          }
        }
        offered(DatabaseFailure.KeyLost) shouldBe List(4) { true }
        offered(DatabaseFailure.Unreadable) shouldBe List(4) { true }
        offered(DatabaseFailure.KeyUnavailable) shouldBe listOf(false, false, true, true)
        offered(DatabaseFailure.NoSpace) shouldBe List(4) { false }
      }
    }

    test("the offer says from when the copy is; an empty copy is no copy; one that cannot be read now is no offer") {
      runTest {
        fun offer(copy: suspend () -> Backup?) = App(this, safetyCopy = copy).apply { opening = LOST }.apply { launch() }
        offer { OLD_PHONE }.failure.startAfresh shouldBe StartAfresh(METADATA.createdAt)
        offer { null }.failure.startAfresh shouldBe StartAfresh(null)
        offer { Backup(metadata = METADATA, settings = mapOf("app-theme" to "dark")) }.failure.startAfresh shouldBe StartAfresh(null)
        val unread = offer { throw IOException("later") }
        unread.failure.startAfresh shouldBe null
        unread.errors shouldBe listOf("safety_copy_not_read", "database_open_failed")
      }
    }

    test("the copy is handed over, then the database is set aside, then the startup from the beginning") {
      runTest {
        val app = App(this, safetyCopy = { OLD_PHONE }).apply { opening = LOST }
        app.launch()
        app.steps.clear()
        app.startAfresh()
        // the second hand-over is step 1 of a startup without a database: the same copy, nothing is added
        app.steps shouldBe listOf("restore later", "set aside", "restore later", "open", "prepare", "flavor", "migrate")
        app.handedOver shouldBe listOf(OLD_PHONE, OLD_PHONE)
        app.startup.state.value shouldBe DatabaseState.Ready
        app.gate.isCompleted shouldBe true
        app.events.last() shouldBe ("database_open" to mapOf("result" to "ok", "kind" to "key_lost", "attempt" to 1))
      }
    }

    test("pair: without a copy the app starts empty") {
      runTest {
        val app = App(this).apply { opening = LOST }
        app.launch()
        app.steps.clear()
        app.startAfresh()
        app.steps shouldBe listOf("set aside", "open", "prepare", "flavor", "migrate")
      }
    }

    test("the copy cannot be read or handed over, or is gone: the database stays where it is, and the user is told") {
      runTest {
        val noSpace = App(this, safetyCopy = { OLD_PHONE }).apply { onRestoreLater = { throw IOException("no space left") } }
        var reads = 0
        val unread = App(this, safetyCopy = { if (reads++ == 0) OLD_PHONE else throw IOException("later") })
        var asked = 0
        val gone = App(this, safetyCopy = { if (asked++ == 0) OLD_PHONE else null })
        listOf(noSpace, unread, gone).forEach { app ->
          app.opening = LOST
          app.launch()
          val before = app.failure
          app.startAfresh()
          app.steps.filter { it != "restore later" } shouldBe listOf("open")
          app.failure shouldBe before.copy(isNotStartedAfresh = true)
          app.gate.isCompleted shouldBe false
          app.errors.last() shouldBe "database_not_set_aside"
          app.events.last().second["result"] shouldBe "refused"
        }
      }
    }

    test("the database cannot be set aside: it is not opened, the offer stays, and the next tap does the whole of it") {
      runTest {
        val app = App(this, safetyCopy = { OLD_PHONE }).apply { opening = LOST }
        app.launch()
        app.steps.clear()
        app.onSetAside = { failed(DatabaseFailure.NoSpace) }
        app.startAfresh()
        app.steps shouldBe listOf("restore later", "set aside")
        app.failure.reason shouldBe DatabaseFailure.KeyLost
        app.failure.isNotStartedAfresh shouldBe true

        app.onSetAside = { null }
        app.startAfresh()
        app.startup.state.value shouldBe DatabaseState.Ready
      }
    }

    test("tapped twice: done once") {
      runTest {
        val opens = App(this).apply { opening = LOST }
        val fails = App(this).apply { opening = LOST }.apply { onSetAside = { failed(DatabaseFailure.NoSpace) } }
        listOf(opens, fails).forEach { app ->
          app.launch()
          val seen = app.failure
          repeat(3) { app.startup.startAfresh(seen) }
          if (app === opens) app.opening = { DatabaseOpening.Ready("database") }
          runCurrent()
          app.steps.count { it == "set aside" } shouldBe 1
        }
      }
    }

    test("the database has opened after all, or the failure is another one by now: what the user confirmed before does nothing") {
      runTest {
        val opened = App(this).apply { opening = LOST }
        val another = App(this).apply { opening = LOST }
        opened.launch()
        another.launch()
        val seen = opened.failure
        opened.opening = { DatabaseOpening.Ready("database") }
        another.opening = { failed(DatabaseFailure.NoSpace) }
        listOf(opened, another).forEach { app ->
          app.startup.start()
          app.startup.startAfresh(seen)
          runCurrent()
          app.steps.count { it == "set aside" } shouldBe 0
        }
        opened.startup.state.value shouldBe DatabaseState.Ready
      }
    }

    test("what is not offered is not done") {
      runTest {
        val app = App(this).apply { opening = { failed(DatabaseFailure.KeyUnavailable) } }
        app.launch()
        app.startup.startAfresh(app.failure)
        runCurrent()
        app.steps shouldBe listOf("open")
      }
    }

    test("the process ends after any step: the next launch hands the copy over again and starts, or shows the same failure") {
      runTest {
        var isDatabaseThere = true
        fun process() = App(this, databaseExists = { isDatabaseThere }, safetyCopy = { OLD_PHONE }).apply {
          opening = { if (isDatabaseThere) failed(DatabaseFailure.KeyLost) else DatabaseOpening.Ready("database") }
        }
        // killed after the hand-over: the database is where it was
        process().apply {
          launch()
          onRestoreLater = { throw Killed() }
          startAfresh()
        }
        process().apply { launch() }.failure.startAfresh shouldBe StartAfresh(METADATA.createdAt)
        // killed after the files were moved
        process().apply {
          launch()
          onSetAside = {
            isDatabaseThere = false
            throw Killed()
          }
          startAfresh()
        }
        process().apply { launch() }.steps shouldBe listOf("restore later", "open", "prepare", "flavor", "migrate")
      }
    }

    test("the texts: a failure is final only together with the way out of it") {
      val offer = StartAfresh(null)
      DatabaseState.Failed(DatabaseFailure.NoSpace, 1).explanation() shouldBe R.string.database_no_space
      DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 3, offer).explanation() shouldBe R.string.database_temporary_failure
      listOf(DatabaseFailure.KeyLost, DatabaseFailure.Unreadable).forEach { reason ->
        DatabaseState.Failed(reason, 1, offer).explanation() shouldBe R.string.database_unreadable
        DatabaseState.Failed(reason, 1).explanation() shouldBe R.string.database_temporary_failure
      }
    }

    test("a counter that cannot be written stops nothing") {
      runTest {
        val broken = object : FailedLaunches {
          override fun count(): Int = throw IOException("not read")
          override fun add(): Int = throw IOException("no space left")
          override fun reset() = throw IOException("no space left")
        }
        val app = App(this, failedLaunches = broken).apply { opening = { failed(DatabaseFailure.NoSpace) } }
        app.launch()
        app.see()
        app.startup.state.value shouldBe DatabaseState.Failed(DatabaseFailure.NoSpace, 1)
        app.opening = { DatabaseOpening.Ready("database") }
        app.launch()
        app.startup.state.value shouldBe DatabaseState.Ready
      }
    }

    test("database_open: one per failed attempt, three known values and nothing else; none when the database opens") {
      runTest {
        val app = App(this)
        DatabaseFailure.entries.forEach { reason ->
          app.opening = { failed(reason) }
          app.launch()
        }
        app.opening = { DatabaseOpening.Ready("database") }
        app.launch()
        app.events shouldBe listOf("no_space", "key_unavailable", "key_lost", "unreadable").map {
          "database_open" to mapOf("result" to "failed", "kind" to it, "attempt" to 1)
        }
        app.errors shouldBe List(DatabaseFailure.entries.size) { "database_open_failed" }
      }
    }

    // ---- the copy for the cloud ----

    test("onBackup writes nothing unless the database is ready, and does not even ask for a copy") {
      runTest {
        val notReady = DatabaseFailure.entries.map<DatabaseFailure, () -> DatabaseOpening<*>> { reason -> { failed(reason) } } +
          { throw UnsatisfiedLinkError("no sqlcipher") }
        notReady.forEach { opening ->
          val app = App(this).apply { this.opening = opening }
          app.launch()
          app.startup.copyForCloud { error("must not be asked") } shouldBe null
        }
      }
    }

    test("pair: a backup that comes during the startup waits for its end, then gets the copy") {
      runTest {
        val migration = CompletableDeferred<Unit>()
        val app = App(this).apply { onMigrate = { migration.await() } }
        app.launch()
        val copy = async { app.startup.copyForCloud { OLD_PHONE } }
        runCurrent()
        copy.isCompleted shouldBe false

        migration.complete(Unit)
        copy.await()?.toList() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    test("a copy without a record of the user is not sent: the previous one stays in the cloud") {
      runTest {
        val app = App(this)
        app.launch()
        val untouched = Backup(metadata = OLD_PHONE.metadata, bookPreferences = OLD_PHONE.bookPreferences)
        app.startup.copyForCloud { untouched } shouldBe null
      }
    }

    // R23A-3, R23B-5: like the safety copy, see `SafetyCopyTest`.
    test("a copy that has left something out is not sent, however large it is") {
      runTest {
        val app = App(this)
        app.launch()
        app.startup.copyForCloud { onIncomplete -> OLD_PHONE.also { onIncomplete() } } shouldBe null
      }
    }

    // The agent itself does not run on a plain JVM.
    test("the agent exports nowhere but in copyForCloud, and passes on that a copy is not whole") {
      val agent = scanFiles("app-compose/src/main").single { it.relativePath.endsWith("/PwsBackupAgent.kt") }.code
      Regex("""exportBackup\(""").findAll(agent).count() shouldBe 1
      Regex("""\.copyForCloud \{[^}]*exportBackup\(""").findAll(agent).count() shouldBe 1
      Regex("""\.copyForCloud \{ onIncomplete ->[^}]*exportBackup\([^}]*onIncomplete\(\)""").findAll(agent).count() shouldBe 1
    }

    test("a startup that does not end leaves the previous copy in the cloud") {
      runTest {
        val app = App(this).apply { onMigrate = { CompletableDeferred<Unit>().await() } }
        app.launch()
        val copy = async { app.startup.copyForCloud { error("must not be asked") } }
        advanceTimeBy(1.minutes)
        copy.isCompleted shouldBe true
        copy.await() shouldBe null
        app.stop()
      }
    }
  })

private val LOST: () -> DatabaseOpening<*> = { failed(DatabaseFailure.KeyLost) }

private fun failed(reason: DatabaseFailure) = DatabaseOpening.Failed(reason, IOException("a verse of the user's song"))

/** One process of the app around the real [DatabaseStartup]. */
private class App(
  private val test: TestScope,
  databaseExists: () -> Boolean,
  safetyCopy: suspend () -> Backup? = { null },
  failedLaunches: FailedLaunches = SharedPrefsFailedLaunches(prefs()),
) {
  constructor(
    test: TestScope,
    databaseExists: Boolean = true,
    safetyCopy: suspend () -> Backup? = { null },
    failedLaunches: FailedLaunches = SharedPrefsFailedLaunches(prefs()),
  ) : this(test, { databaseExists }, safetyCopy, failedLaunches)

  val steps = mutableListOf<String>()
  val handedOver = mutableListOf<Backup>()
  val events = mutableListOf<Pair<String, Map<String, Any?>>>()
  val errors = mutableListOf<String?>()
  val uncaught = mutableListOf<Throwable>()
  val gate = CompletableDeferred<Unit>()

  var opening: () -> DatabaseOpening<*> = { DatabaseOpening.Ready("database") }
  var onRestoreLater: () -> Unit = {}
  var onSetAside: () -> DatabaseOpening.Failed? = { null }
  private var isSetAside = false
  var onFlavorTasks: () -> Unit = {}
  var onMigrate: suspend () -> Unit = {}
  var migrated: List<LegacyMigrationOutcome> = emptyList()
  var onApply: () -> Unit = {}

  private val job = SupervisorJob()

  private val telemetry = object : Telemetry {
    override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
      attributes shouldBe emptyMap()
      errors += message
    }
    override fun log(message: String) = Unit
    override fun event(name: String, params: Map<String, Any?>) {
      events += name to params
    }
    override fun setUserProperty(key: String, value: String?) = Unit
  }

  val startup = DatabaseStartup(
    scope = CoroutineScope(job + StandardTestDispatcher(test.testScheduler) + CoroutineExceptionHandler { _, e -> uncaught += e }),
    operations = DatabaseStartup.Operations(
      databaseExists = { databaseExists() && !isSetAside },
      safetyCopy = safetyCopy,
      restoreLater = { copy ->
        steps += "restore later"
        onRestoreLater()
        handedOver += copy
      },
      open = {
        steps += "open"
        opening()
      },
      setAside = {
        steps += "set aside"
        onSetAside().also { isSetAside = it == null }
      },
      preparePendingRestore = { steps += "prepare" },
      flavorTasks = {
        steps += "flavor"
        onFlavorTasks()
      },
      migrateLegacyDatabases = {
        steps += "migrate"
        onMigrate()
        migrated
      },
      applyPendingRestore = {
        steps += "apply"
        onApply()
      },
    ),
    migrationDone = gate,
    failedLaunches = failedLaunches,
    telemetry = telemetry,
  )

  fun launch() {
    startup.start()
    test.runCurrent()
  }

  /** What the screen shows; not there - the test has gone wrong. */
  val failure: DatabaseState.Failed get() = startup.state.value.shouldBeInstanceOf<DatabaseState.Failed>()

  /** The user looks at the screen. */
  fun see() {
    startup.onFailureShown()
    test.runCurrent()
  }

  /** The user confirms; from now on the database opens. */
  fun startAfresh() {
    val seen = failure
    val before = opening
    opening = { if (isSetAside) DatabaseOpening.Ready("database") else before() }
    startup.startAfresh(seen)
    test.runCurrent()
  }

  fun stop() = job.cancel()
}

/** `SharedPreferences` in memory with what [SharedPrefsFailedLaunches] uses of it. */
private fun prefs(): () -> SharedPreferences {
  val values = mutableMapOf<Any?, Any?>()
  fun <T : Any> fake(type: Class<T>, answer: (T, String, List<Any?>) -> Any?): T = type.cast(
    Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, args -> answer(type.cast(self)!!, method.name, args.orEmpty().toList()) },
  )!!
  val editor = fake(SharedPreferences.Editor::class.java) { self, method, args ->
    when (method) {
      "putInt" -> self.also { values[args[0]] = args[1] }
      "remove" -> self.also { values.remove(args[0]) }
      "commit" -> true
      else -> error("not expected: $method")
    }
  }
  val prefs = fake(SharedPreferences::class.java) { _, method, args ->
    when (method) {
      "getInt" -> values[args[0]] ?: args[1]
      "contains" -> args[0] in values
      "edit" -> editor
      else -> error("not expected: $method")
    }
  }
  return { prefs }
}
