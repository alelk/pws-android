package io.github.alelk.pws.database

import android.content.Context
import io.github.alelk.pws.data.repository.room.transaction.RoomTransactionRunner
import io.github.alelk.pws.database.security.FakePreferences
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry

/** [migrateDataTo] with the ports the app gives it, and the records of the installed books applied after it. */
internal suspend fun MigrationDbSource.migrateDataTo(currentDatabase: PwsDatabase): Result<MigrationReport> {
  val records = WaitingRecords(currentDatabase)
  val handedOver = HandedOverKinds(FakePreferences(), "pws.old.db")
  return migrateDataTo(currentDatabase, RoomTransactionRunner(currentDatabase), NoOpTelemetry, handedOver, records::accept)
    .onSuccess { records.apply() }
}

/** The migration at the start of the app, [migrateDataFromPrevDatabase], and what comes right after it. */
internal suspend fun migrateDataFromPrevDatabase(
  context: Context,
  currentDatabase: PwsDatabase,
  passphrase: ByteArray,
  records: WaitingRecords = WaitingRecords(currentDatabase),
): List<LegacyMigrationOutcome> =
  migrateDataFromPrevDatabase(context, currentDatabase, passphrase, RoomTransactionRunner(currentDatabase), NoOpTelemetry, accept = records::accept)
    .also { records.apply() }
