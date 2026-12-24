package io.github.alelk.pws.android.compose

import io.github.alelk.pws.contentdelivery.install.SeedBooksFromAssetsUseCase
import io.github.alelk.pws.features.platform.AppStartupTasks
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android [AppStartupTasks]: the startup work of `MainActivity`, moved as is (plan 2026-09-30, step 05.1).
 *
 * Both tasks wait for [migrationGate] (README §6 p. 2): a book seeded or a backup restored before the
 * legacy-database migration has finished would cost the user the favorites and history of every
 * other book (plan 2026-09-29, C2).
 */
class AndroidAppStartupTasks internal constructor(
  private val migrationGate: LegacyMigrationGate,
  private val operations: StartupOperations,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AppStartupTasks {

  constructor(
    migrationGate: LegacyMigrationGate,
    seedBooksFromAssets: SeedBooksFromAssetsUseCase,
    applyPendingRestore: suspend () -> Unit,
  ) : this(
    migrationGate = migrationGate,
    operations = StartupOperations(seedBooksFromAssets = { seedBooksFromAssets.invoke() }, applyPendingRestore = applyPendingRestore),
  )

  /** The platform calls behind the tasks; a seam for tests. */
  internal class StartupOperations(val seedBooksFromAssets: suspend () -> Boolean, val applyPendingRestore: suspend () -> Unit)

  override suspend fun seedPreloadedBooks(): Boolean = migrationGate.afterMigration { operations.seedBooksFromAssets() }

  // On every new book install: the user's records of a copy or of an old database wait in the pending restore until their books are
  // installed. Only after the startup migration has finished.
  override suspend fun onBooksInstalled(count: Int) {
    if (count > 0) {
      migrationGate.await()
      withContext(ioDispatcher) { operations.applyPendingRestore() }
    }
  }
}
