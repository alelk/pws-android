package io.github.alelk.pws.android.compose

import android.content.SharedPreferences
import io.github.alelk.pws.database.DatabaseFailure
import io.github.alelk.pws.database.DatabaseOpening
import io.github.alelk.pws.database.LegacyMigrationOutcome
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.github.alelk.pws.domain.telemetry.TelemetryEvent
import io.github.alelk.pws.domain.telemetry.TelemetryResult
import io.github.alelk.pws.portable.model.Backup
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Whether the app may use the database. */
internal sealed interface DatabaseState {
  data object Opening : DatabaseState

  /** The database is open, and everything of the startup that goes before the first screen is done. */
  data object Ready : DatabaseState

  /** [failedLaunches] in a row have come to this, the present one included. */
  data class Failed(val reason: DatabaseFailure, val failedLaunches: Int) : DatabaseState

  /** The installation itself is broken, e.g. the native library is not there. There is nothing to offer: the screen throws [error]. */
  class Broken(val error: Error) : DatabaseState
}

/**
 * The startup of the app up to the first screen that needs the database; "try again" is the same function. The order is what
 * keeps the user's data (plan 2026-12-23, step 20.3):
 *
 * 1. no file of the database, and there is a safety copy → the copy goes to [PendingRestore]. Before the opening, which makes the
 *    file: after it nobody could tell that the data had been lost. If the copy cannot be handed over, nothing is opened;
 * 2. the database is opened and asked one question;
 * 3. [PendingRestore.prepare]: it compares a copy left by 3.8.1 with what is in the database, and neither the migration nor a new book
 *    may have added anything by then. Then the flavor's tasks and the migration of the databases of older versions;
 * 4. [migrationDone] opens [LegacyMigrationGate] - whatever has come of 3, and never without a database.
 *
 * No Android in the class, so its locks (`DatabaseStartupTest`) run on a plain JVM; the app's one is put together in `di/StartupModule.kt`.
 *
 * @param scope outlives the screens: a recreated activity must not cut the startup short
 */
internal class DatabaseStartup(
  private val scope: CoroutineScope,
  private val operations: Operations,
  private val migrationDone: CompletableDeferred<Unit>,
  private val failedLaunches: FailedLaunches,
  private val telemetry: Telemetry,
) {
  /** What the startup is made of. */
  @Suppress("LongParameterList") // one step of the startup each
  class Operations(
    val databaseExists: () -> Boolean,
    /**
     * The safety copy of the user's data, or null when there is none. An exception means that a later attempt may read it, and the
     * database is not opened until then; a copy that can never be read is null.
     */
    val safetyCopy: suspend () -> Backup?,
    val restoreLater: suspend (Backup) -> Unit,
    val open: () -> DatabaseOpening<*>,
    val preparePendingRestore: suspend () -> Unit,
    val flavorTasks: suspend () -> Unit,
    val migrateLegacyDatabases: suspend () -> List<LegacyMigrationOutcome>,
  )

  private val mutableState = MutableStateFlow<DatabaseState>(DatabaseState.Opening)
  val state: StateFlow<DatabaseState> = mutableState.asStateFlow()

  private val turn = Mutex()

  /** The number of this launch among the failed ones; every "try again" of a launch belongs to it. */
  private var thisLaunch: Int? = null

  /** Does nothing when the database is ready; called while another run is on, waits for its outcome first. */
  fun start(): Job = scope.launch {
    turn.withLock { if (mutableState.value != DatabaseState.Ready) run() }
  }

  /** What the run that is on, or the last one, has come to. */
  suspend fun outcome(): DatabaseState = state.first { it != DatabaseState.Opening }

  private suspend fun run() {
    mutableState.value = DatabaseState.Opening
    when (val opening = open()) {
      is DatabaseOpening.Ready -> {
        catchingFailure { failedLaunches.reset() }
        try {
          beforeTheFirstScreen()
        } finally {
          // A failed migration must never keep the app on the loading screen.
          migrationDone.complete(Unit)
          mutableState.value = DatabaseState.Ready
        }
      }

      is DatabaseOpening.Failed -> {
        val launch = thisLaunch ?: catchingFailure { failedLaunches.add() }.getOrDefault(1).also { thisLaunch = it }
        mutableState.value = DatabaseState.Failed(opening.reason, launch)
        telemetry.reportDatabaseFailure(opening, launch)
      }
    }
  }

  @Suppress("TooGenericExceptionCaught") // rethrown; the state must not stay Opening
  private suspend fun open(): DatabaseOpening<*> = try {
    catchingFailure {
      if (!operations.databaseExists()) operations.safetyCopy()?.let { operations.restoreLater(it) }
      operations.open()
    }.getOrElse { DatabaseOpening.Failed(DatabaseFailure.KeyUnavailable, it) }
  } catch (e: Error) {
    mutableState.value = DatabaseState.Broken(e)
    throw e
  }

  private suspend fun beforeTheFirstScreen() {
    operations.preparePendingRestore()
    catchingFailure { operations.flavorTasks() }.onFailure { telemetry.recordError(it, "flavor_startup_failed") }
    telemetry.reportLegacyMigration(operations.migrateLegacyDatabases())
  }
}

/** One `database_open` event per failed attempt: the reason and the number of the launch. The error goes without its message. */
private fun Telemetry.reportDatabaseFailure(failed: DatabaseOpening.Failed, launch: Int) {
  event(
    TelemetryEvent.DATABASE_OPEN,
    mapOf(
      TelemetryAttr.RESULT to TelemetryResult.FAILED,
      TelemetryAttr.KIND to failed.reason.id,
      TelemetryAttr.ATTEMPT to launch,
    ),
  )
  recordError(failed.cause, "database_open_failed")
}

/** How many launches in a row have not opened the database. */
internal interface FailedLaunches {
  /** One more; returns how many there are now. */
  fun add(): Int

  fun reset()
}

/** [FailedLaunches] in `SharedPreferences`, asked for when needed. `commit()`: the user may kill the app the next moment. */
internal class SharedPrefsFailedLaunches(private val prefs: () -> SharedPreferences) : FailedLaunches {
  override fun add(): Int {
    val count = prefs().getInt(KEY_COUNT, 0) + 1
    prefs().edit().putInt(KEY_COUNT, count).commit()
    return count
  }

  override fun reset() {
    if (prefs().contains(KEY_COUNT)) prefs().edit().remove(KEY_COUNT).commit()
  }

  companion object {
    const val FILE_NAME = "pws_database_open"
    private const val KEY_COUNT = "failed_launches"
  }
}
