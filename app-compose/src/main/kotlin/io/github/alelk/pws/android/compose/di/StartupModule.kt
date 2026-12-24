package io.github.alelk.pws.android.compose.di

import android.content.Context
import io.github.alelk.pws.android.compose.AndroidAppStartupTasks
import io.github.alelk.pws.android.compose.BackupManager
import io.github.alelk.pws.android.compose.BuildConfig
import io.github.alelk.pws.android.compose.DatabaseStartup
import io.github.alelk.pws.android.compose.DatabaseState
import io.github.alelk.pws.android.compose.LegacyMigrationGate
import io.github.alelk.pws.android.compose.PendingRestore
import io.github.alelk.pws.android.compose.SafetyCopy
import io.github.alelk.pws.android.compose.SharedPrefsFailedLaunches
import io.github.alelk.pws.android.compose.flavor.flavorStartupTasks
import io.github.alelk.pws.android.compose.pendingRestore
import io.github.alelk.pws.database.PwsDatabaseProvider
import io.github.alelk.pws.domain.book.repository.BookReadRepository
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookObserveRepository
import io.github.alelk.pws.domain.songnumber.repository.SongNumberReadRepository
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.features.platform.AppStartupTasks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import org.koin.android.ext.koin.androidContext
import org.koin.core.scope.Scope
import org.koin.dsl.module

/** The startup of the app, see [DatabaseStartup]; it runs in [applicationScope]. */
internal fun startupModule(applicationScope: CoroutineScope) = module {
  // Opens once the legacy-database migration has finished; seeding, onboarding and the pending backup restore wait for it.
  val legacyMigrationDone = CompletableDeferred<Unit>()
  single { LegacyMigrationGate(legacyMigrationDone) }
  single {
    DatabaseStartup(
      scope = applicationScope,
      operations = databaseStartupOperations(),
      migrationDone = legacyMigrationDone,
      failedLaunches = SharedPrefsFailedLaunches {
        androidContext().getSharedPreferences(SharedPrefsFailedLaunches.FILE_NAME, Context.MODE_PRIVATE)
      },
      telemetry = get<Telemetry>(),
    )
  }
  // `get()` of the repositories stays inside the lambdas: DatabaseStartup gets this one before there is a database.
  single {
    pendingRestore(
      dir = androidContext().filesDir,
      telemetry = get<Telemetry>(),
      isDatabaseOpen = { PwsDatabaseProvider.isOpen },
      books = { get<BookReadRepository>() },
      installedBooks = { get<InstalledBookObserveRepository>() },
      songNumbers = { get<SongNumberReadRepository>() },
      backupManager = { get<BackupManager>() },
      makeDurable = { get<CommitDurability>().ensure() },
    )
  }
  // Made at the first leaving of the app or for a startup without a database. `export` waits for Ready: nothing here opens the database.
  single {
    SafetyCopy(
      dir = androidContext().filesDir,
      versionCode = BuildConfig.VERSION_CODE,
      scope = applicationScope,
      isReady = { get<DatabaseStartup>().state.value == DatabaseState.Ready },
      export = { onIncomplete -> get<BackupManager>().exportBackup("safety-copy", onIncomplete) },
      telemetry = get<Telemetry>(),
    )
  }
  // The platform half of pws-core's AppStartupModel (featuresModule): seeding and the post-install
  // backup restore, both behind the gate above.
  single<AppStartupTasks> {
    AndroidAppStartupTasks(
      migrationGate = get(),
      seedBooksFromAssets = get(),
      applyPendingRestore = { get<PendingRestore>().apply() },
    )
  }
}

/** Every `get()` stays inside its lambda: nothing here is made before its step. */
private fun Scope.databaseStartupOperations() = DatabaseStartup.Operations(
  databaseExists = { PwsDatabaseProvider.databaseExists(androidContext()) },
  safetyCopy = { get<SafetyCopy>().restorable() },
  restoreLater = { copy -> get<PendingRestore>().add(copy, newWins = true) },
  open = { PwsDatabaseProvider.open(androidContext()) },
  setAside = { PwsDatabaseProvider.setAside(androidContext()) },
  preparePendingRestore = { get<PendingRestore>().prepare() },
  flavorTasks = { flavorStartupTasks(getKoin()) },
  // A copy that waits already, from the cloud or from the safety copy, is newer than an old database.
  migrateLegacyDatabases = {
    PwsDatabaseProvider.runLegacyMigration(androidContext(), get(), get()) { records -> get<PendingRestore>().add(records, newWins = false) }
  },
  applyPendingRestore = { get<PendingRestore>().apply() },
)
