package io.github.alelk.pws.database

import android.content.Context
import io.github.alelk.pws.data.repository.room.transaction.RoomTransactionRunner
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry

/** [migrateDataTo] with the ports the app gives it. */
internal suspend fun MigrationDbSource.migrateDataTo(currentDatabase: PwsDatabase): Result<MigrationReport> =
  migrateDataTo(currentDatabase, RoomTransactionRunner(currentDatabase), NoOpTelemetry)

/** [migrateDataFromPrevDatabase] with the ports the app gives it. */
internal suspend fun migrateDataFromPrevDatabase(
  context: Context,
  currentDatabase: PwsDatabase,
  passphrase: ByteArray,
  countAttempt: Boolean = true,
): List<LegacyMigrationOutcome> =
  migrateDataFromPrevDatabase(context, currentDatabase, passphrase, RoomTransactionRunner(currentDatabase), NoOpTelemetry, countAttempt)
