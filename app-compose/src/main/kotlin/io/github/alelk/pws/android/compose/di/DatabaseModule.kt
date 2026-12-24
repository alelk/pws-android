package io.github.alelk.pws.android.compose.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import io.github.alelk.pws.android.compose.BackupManager
import io.github.alelk.pws.android.compose.DataStoreBackupSettings
import io.github.alelk.pws.android.compose.PendingRestore
import io.github.alelk.pws.android.compose.appSettingsDataStore
import io.github.alelk.pws.database.PwsDatabase
import io.github.alelk.pws.database.PwsDatabaseProvider
import io.github.alelk.pws.database.makeCommitsDurable
import io.github.alelk.pws.portable.backup.BackupSettingsPort
import io.github.alelk.pws.portable.backup.ExportBackupUseCase
import io.github.alelk.pws.portable.backup.RestoreBackupUseCase
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
internal val databaseModule = module {
  // Opened by DatabaseStartup alone; whoever asks before that gets an exception, and a new try the next time.
  single<PwsDatabase> { PwsDatabaseProvider.getDatabase() }
  single<DataStore<Preferences>> { androidContext().appSettingsDataStore() }
  // Backup use cases over the repositories of repoRoomModule; settings: the raw `app-theme` of the DataStore above.
  single<BackupSettingsPort> { DataStoreBackupSettings(get<DataStore<Preferences>>()) }
  single { ExportBackupUseCase(get(), get(), get(), get(), get(), get(), get(), get(), get<Clock>()) }
  single { RestoreBackupUseCase(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
  single { CommitDurability { get<PwsDatabase>().makeCommitsDurable() } }
  // PendingRestore (startupModule) exports the database through BackupManager: `get()` inside the lambda breaks the circle.
  single { BackupManager(get(), get()) { onIncomplete, exportOwn -> get<PendingRestore>().exportWithPending(onIncomplete, exportOwn) } }
}
