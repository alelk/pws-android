@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.alelk.pws.android.compose

import android.content.SharedPreferences
import io.github.alelk.pws.android.compose.architecture.scanFiles
import io.github.alelk.pws.database.DatabaseFailure
import io.github.alelk.pws.database.DatabaseOpening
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
 * The startup of the app (plan 2026-12-23, step 20.3): its order, and what a launch without a database does.
 *
 * The mine: the database is opened - and its file created - before the safety copy is handed over, and the loss is never noticed;
 * a launch without a database lets the migration, the gate or the cloud copy go on as if it were empty.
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
            app.startup.state.value shouldBe DatabaseState.Failed(reason, 1)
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
          .apply { this.opening = { opening } }.apply { repeat(attempts) { launch() } }.startup.state.value

        val noKey = failed(DatabaseFailure.KeyUnavailable)
        launch(noKey) shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 1)
        launch(noKey, attempts = 3) shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 2)
        launch(noKey) shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 3)
        launch(DatabaseOpening.Ready("database")) shouldBe DatabaseState.Ready
        launch(noKey) shouldBe DatabaseState.Failed(DatabaseFailure.KeyUnavailable, 1)
      }
    }

    test("a counter that cannot be written stops nothing") {
      runTest {
        val broken = object : FailedLaunches {
          override fun add(): Int = throw IOException("no space left")
          override fun reset() = throw IOException("no space left")
        }
        val app = App(this, failedLaunches = broken).apply { opening = { failed(DatabaseFailure.NoSpace) } }
        app.launch()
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

    // The agent itself does not run on a plain JVM.
    test("the agent exports nowhere but in copyForCloud") {
      val agent = scanFiles("app-compose/src/main").single { it.relativePath.endsWith("/PwsBackupAgent.kt") }.code
      Regex("""exportBackup\(""").findAll(agent).count() shouldBe 1
      Regex("""\.copyForCloud \{[^}]*exportBackup\(""").findAll(agent).count() shouldBe 1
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

private fun failed(reason: DatabaseFailure) = DatabaseOpening.Failed(reason, IOException("a verse of the user's song"))

/** One process of the app around the real [DatabaseStartup]. */
private class App(
  private val test: TestScope,
  databaseExists: Boolean = true,
  safetyCopy: suspend () -> Backup? = { null },
  failedLaunches: FailedLaunches = SharedPrefsFailedLaunches(prefs()),
) {
  val steps = mutableListOf<String>()
  val handedOver = mutableListOf<Backup>()
  val events = mutableListOf<Pair<String, Map<String, Any?>>>()
  val errors = mutableListOf<String?>()
  val uncaught = mutableListOf<Throwable>()
  val gate = CompletableDeferred<Unit>()

  var opening: () -> DatabaseOpening<*> = { DatabaseOpening.Ready("database") }
  var onRestoreLater: () -> Unit = {}
  var onFlavorTasks: () -> Unit = {}
  var onMigrate: suspend () -> Unit = {}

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
      databaseExists = { databaseExists },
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
      preparePendingRestore = { steps += "prepare" },
      flavorTasks = {
        steps += "flavor"
        onFlavorTasks()
      },
      migrateLegacyDatabases = {
        steps += "migrate"
        onMigrate()
        emptyList()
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
