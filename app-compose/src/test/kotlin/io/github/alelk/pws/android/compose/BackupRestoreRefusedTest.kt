@file:OptIn(ExperimentalTime::class)

package io.github.alelk.pws.android.compose

import arrow.core.Either
import io.github.alelk.pws.domain.bookstatistic.command.UpdateBookStatisticCommand
import io.github.alelk.pws.domain.bookstatistic.model.BookStatisticDetail
import io.github.alelk.pws.domain.bookstatistic.repository.BookStatisticRepository
import io.github.alelk.pws.domain.core.error.DomainError
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.core.transaction.NoopTransactionRunner
import io.github.alelk.pws.portable.backup.ExportBackupUseCase
import io.github.alelk.pws.portable.backup.RestoreBackupUseCase
import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.lang.reflect.Proxy
import kotlin.time.ExperimentalTime

/**
 * [BackupManager.restoreBackup] says which section was refused as a value, not only in the message: the section goes
 * to telemetry, the message may quote the user (plan 2026-12-23, step 17). The rest of [BackupManager] is covered by
 * `BackupManagerTest` (Robolectric).
 */
class BackupRestoreRefusedTest :
  FunSpec({

    test("a refused restore is thrown with its section") {
      val noSpace = DomainError.Infrastructure("no space left")
      val refusing = object : BookStatisticRepository by unused() {
        override suspend fun get(id: BookId) = BookStatisticDetail(id)
        override suspend fun update(command: UpdateBookStatisticCommand) = Either.Left(noSpace)
      }
      val export = ExportBackupUseCase(
        favorites = unused(),
        songs = unused(),
        tags = unused(),
        songTags = unused(),
        bookStatistics = unused(),
        history = unused(),
        settings = unused(),
        txRunner = unused(),
        clock = unused(),
      )
      val restore = RestoreBackupUseCase(
        songNumbers = unused(),
        songsRead = unused(),
        songsWrite = unused(),
        favorites = unused(),
        tagsRead = unused(),
        tagsWrite = unused(),
        songTagsRead = unused(),
        songTagsWrite = unused(),
        bookStatistics = refusing,
        history = unused(),
        settings = unused(),
        txRunner = NoopTransactionRunner(),
      )

      val refused = shouldThrow<BackupRestoreRefused> {
        BackupManager(export, restore) { _, exportOwn -> exportOwn() }.restoreBackup(Backup(bookPreferences = OLD_PHONE.bookPreferences))
      }

      refused.section shouldBe "bookPreferences"
      refused.message.orEmpty().startsWith("Backup restore failed (bookPreferences): ") shouldBe true
    }
  })

/** A port this test must not touch. */
private inline fun <reified T : Any> unused(): T {
  val port = T::class.java
  val proxy = Proxy.newProxyInstance(port.classLoader, arrayOf(port)) { _, call, _ -> error("call of ${call.name}") }
  return proxy as T
}
