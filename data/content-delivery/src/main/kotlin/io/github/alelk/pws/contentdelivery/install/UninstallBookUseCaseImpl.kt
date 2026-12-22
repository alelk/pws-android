package io.github.alelk.pws.contentdelivery.install

import arrow.core.Either
import io.github.alelk.pws.domain.booklibrary.repository.BookContentWriter
import io.github.alelk.pws.domain.booklibrary.usecase.UninstallBookUseCase
import io.github.alelk.pws.domain.core.error.DomainError
import io.github.alelk.pws.domain.core.error.describe
import io.github.alelk.pws.domain.core.ids.BookId
import timber.log.Timber

/**
 * Uninstalls a downloaded book through [BookContentWriter.uninstall] (one transaction, pws-core): Left
 * [DomainError.NotFound] for a book that is not installed, [DomainError.Validation] (`NotAllowed`) for a built-in book.
 */
class UninstallBookUseCaseImpl(private val writer: BookContentWriter) : UninstallBookUseCase {
  override suspend fun invoke(bookId: BookId): Either<DomainError, Unit> {
    Timber.i("Uninstalling book $bookId")
    return writer.uninstall(bookId)
      .onRight { Timber.i("Uninstall complete: $bookId") }
      .onLeft { Timber.w("Uninstall of $bookId failed: ${it.describe()}") }
  }
}
