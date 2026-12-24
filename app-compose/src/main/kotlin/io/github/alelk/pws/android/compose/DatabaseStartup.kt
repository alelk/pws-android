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
import kotlinx.datetime.LocalDateTime

/** Whether the app may use the database. */
internal sealed interface DatabaseState {
  data object Opening : DatabaseState

  /** The database is open, and everything of the startup that goes before the first screen is done. */
  data object Ready : DatabaseState

  /**
   * [failedLaunches] in a row have come to this, the present one included. [startAfresh] is null when it is not offered;
   * [isNotStartedAfresh]: the user has just asked for it, and it could not be done.
   */
  data class Failed(val reason: DatabaseFailure, val failedLaunches: Int, val startAfresh: StartAfresh? = null, val isNotStartedAfresh: Boolean = false) :
    DatabaseState

  /** The installation itself is broken, e.g. the native library is not there. There is nothing to offer: the screen throws [error]. */
  class Broken(val error: Error) : DatabaseState
}

/** The offer to start afresh. [copyMadeAt]: the safety copy the user's data will come back from; null - there is none, or nothing in it. */
internal data class StartAfresh(val copyMadeAt: LocalDateTime?)

/**
 * The startup of the app up to the first screen that needs the database; "try again" is the same function. The order is what
 * keeps the user's data (plan 2026-12-23, step 20.3):
 *
 * 1. no file of the database, and there is a safety copy → the copy goes to [PendingRestore]. Before the opening, which makes the
 *    file: after it nobody could tell that the data had been lost. If the copy cannot be handed over, nothing is opened;
 * 2. the database is opened and asked one question;
 * 3. [PendingRestore.prepare]: it compares a copy left by 3.8.1 with what is in the database, and neither the migration nor a new book
 *    may have added anything by then. Then the flavor's tasks and the migration of the databases of older versions, which leaves the
 *    user's records to [PendingRestore]; when there has been such a database, they are applied at once, so that the first screen has them;
 * 4. [migrationDone] opens [LegacyMigrationGate] - whatever has come of 3, and never without a database.
 *
 * **[startAfresh]** goes before it when the user has said so on the screen of a failure (step 20.5). Its order, too, is what keeps the data:
 * the safety copy is handed over to [PendingRestore]; then the files of the database are moved away and a new passphrase is made
 * ([Operations.setAside]); then the startup from the beginning. A failure stops it where it is, and nothing is deleted anywhere.
 * Killed in between: the next launch finds the database whole, or finds none - and that is step 1.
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
    /** Moves the database that does not open away and makes a new passphrase; null when both are done. */
    val setAside: () -> DatabaseOpening.Failed?,
    val preparePendingRestore: suspend () -> Unit,
    val flavorTasks: suspend () -> Unit,
    /** The books of the databases of older versions, if there are none here, and the user's records - to [PendingRestore]. */
    val migrateLegacyDatabases: suspend () -> List<LegacyMigrationOutcome>,
    val applyPendingRestore: suspend () -> Unit,
  )

  private val mutableState = MutableStateFlow<DatabaseState>(DatabaseState.Opening)
  val state: StateFlow<DatabaseState> = mutableState.asStateFlow()

  private val turn = Mutex()

  /** The number of this launch among the failed ones, once it is counted; every "try again" of a launch belongs to it. */
  private var countedLaunch: Int? = null

  /** Does nothing when the database is ready; called while another run is on, waits for its outcome first. */
  fun start(): Job = scope.launch {
    turn.withLock { if (mutableState.value != DatabaseState.Ready) run() }
  }

  /**
   * The user has seen [failed] and has confirmed that they want to start afresh. It holds for that failure only: a second tap, or one that
   * comes after "try again" has changed something, does nothing.
   */
  fun startAfresh(failed: DatabaseState.Failed): Job = scope.launch {
    turn.withLock { if (failed.startAfresh != null && mutableState.value == failed) setAsideAndRun(failed, failed.startAfresh) }
  }

  /** The screen of the failure is before the user. Only such launches are counted: a process may be started for a cloud backup alone. */
  fun onFailureShown(): Job = scope.launch {
    turn.withLock {
      if (countedLaunch == null && mutableState.value is DatabaseState.Failed) countedLaunch = catchingFailure { failedLaunches.add() }.getOrNull()
    }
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
        val launch = countedLaunch ?: (catchingFailure { failedLaunches.count() }.getOrDefault(0) + 1)
        val offer = if (opening.reason.offersStartAfresh(launch)) offerToStartAfresh() else null
        mutableState.value = DatabaseState.Failed(opening.reason, launch, offer)
        telemetry.reportDatabaseFailure(opening, launch)
      }
    }
  }

  private suspend fun open(): DatabaseOpening<*> = attempt {
    if (!operations.databaseExists()) operations.safetyCopy()?.let { operations.restoreLater(it) }
    operations.open()
  }.getOrElse { DatabaseOpening.Failed(DatabaseFailure.KeyUnavailable, it) }

  /** A copy that cannot be read now is no offer: without it the user would lose what the next launch may give back. */
  private suspend fun offerToStartAfresh(): StartAfresh? =
    attempt { StartAfresh(copyMadeAt = operations.safetyCopy()?.takeIf { it.hasUserData() }?.metadata?.createdAt) }
      .onFailure { telemetry.recordError(it, "safety_copy_not_read") }
      .getOrNull()

  private suspend fun setAsideAndRun(failed: DatabaseState.Failed, offer: StartAfresh) {
    mutableState.value = DatabaseState.Opening
    val refusal = attempt {
      val copy = operations.safetyCopy()
      check(copy != null || offer.copyMadeAt == null) { "the safety copy that the user was told about is not there" }
      if (copy != null) operations.restoreLater(copy)
      operations.setAside()
    }.getOrElse { DatabaseOpening.Failed(failed.reason, it) }
    telemetry.reportStartAfresh(failed, refusal?.cause)
    if (refusal == null) run() else mutableState.value = failed.copy(isNotStartedAfresh = true)
  }

  @Suppress("TooGenericExceptionCaught") // rethrown; the state must not stay Opening
  private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    catchingFailure { block() }
  } catch (e: Error) {
    mutableState.value = DatabaseState.Broken(e)
    throw e
  }

  private suspend fun beforeTheFirstScreen() {
    operations.preparePendingRestore()
    catchingFailure { operations.flavorTasks() }.onFailure { telemetry.recordError(it, "flavor_startup_failed") }
    val migrated = operations.migrateLegacyDatabases()
    telemetry.reportLegacyMigration(migrated)
    if (migrated.isNotEmpty()) operations.applyPendingRestore()
  }
}

/**
 * What is final offers it at once. A passing failure of Keystore cannot be told from an eternal one, so it offers it too, but only after
 * the user has restarted the app twice; a full disk never does.
 */
private fun DatabaseFailure.offersStartAfresh(launch: Int): Boolean = when (this) {
  DatabaseFailure.NoSpace -> false
  DatabaseFailure.KeyUnavailable -> launch >= LAUNCHES_BEFORE_START_AFRESH
  DatabaseFailure.KeyLost, DatabaseFailure.Unreadable -> true
}

private const val LAUNCHES_BEFORE_START_AFRESH = 3

/** One `database_open` event per "start afresh": `ok` - the old database is set aside. What comes of the new one is an attempt like any other. */
private fun Telemetry.reportStartAfresh(from: DatabaseState.Failed, error: Throwable?) {
  event(
    TelemetryEvent.DATABASE_OPEN,
    mapOf(
      TelemetryAttr.RESULT to if (error == null) TelemetryResult.OK else TelemetryResult.REFUSED,
      TelemetryAttr.KIND to from.reason.id,
      TelemetryAttr.ATTEMPT to from.failedLaunches,
    ),
  )
  if (error != null) recordError(error, "database_not_set_aside")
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

/** How many launches in a row have shown the user that the database has not opened. */
internal interface FailedLaunches {
  fun count(): Int

  /** One more; returns how many there are now. */
  fun add(): Int

  fun reset()
}

/** [FailedLaunches] in `SharedPreferences`, asked for when needed. `commit()`: the user may kill the app the next moment. */
internal class SharedPrefsFailedLaunches(private val prefs: () -> SharedPreferences) : FailedLaunches {
  override fun count(): Int = prefs().getInt(KEY_COUNT, 0)

  override fun add(): Int {
    val count = count() + 1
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
