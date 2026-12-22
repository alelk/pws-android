package io.github.alelk.pws.contentdelivery.install

import io.github.alelk.pws.domain.booklibrary.model.BookCatalogEntry
import io.github.alelk.pws.domain.booklibrary.model.DownloadState
import io.github.alelk.pws.domain.booklibrary.usecase.InstallBookUseCase
import io.github.alelk.pws.domain.booklibrary.usecase.UpdateInstalledBookUseCase
import kotlinx.coroutines.flow.Flow

class UpdateInstalledBookUseCaseImpl(private val installBookUseCase: InstallBookUseCase) : UpdateInstalledBookUseCase {
  override fun invoke(entry: BookCatalogEntry): Flow<DownloadState> = installBookUseCase(entry)
}
