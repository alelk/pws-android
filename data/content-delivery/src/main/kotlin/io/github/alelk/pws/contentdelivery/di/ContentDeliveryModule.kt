package io.github.alelk.pws.contentdelivery.di

import android.content.Context
import io.github.alelk.pws.contentdelivery.ContentKeyProvider
import io.github.alelk.pws.contentdelivery.catalog.MultiSourceBookCatalogRepository
import io.github.alelk.pws.contentdelivery.catalog.SharedPrefsPreferredCatalogSourceStore
import io.github.alelk.pws.contentdelivery.install.BookImporterImpl
import io.github.alelk.pws.contentdelivery.install.ImportBundleFromFileUseCase
import io.github.alelk.pws.contentdelivery.install.InstallBookUseCaseImpl
import io.github.alelk.pws.contentdelivery.install.SeedBooksFromAssetsUseCase
import io.github.alelk.pws.contentdelivery.install.UninstallBookUseCaseImpl
import io.github.alelk.pws.contentdelivery.install.UpdateInstalledBookUseCaseImpl
import io.github.alelk.pws.domain.booklibrary.model.ContentSource
import io.github.alelk.pws.domain.booklibrary.repository.BookCatalogRepository
import io.github.alelk.pws.domain.booklibrary.repository.BookContentWriter
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookReadRepository
import io.github.alelk.pws.domain.booklibrary.usecase.InstallBookUseCase
import io.github.alelk.pws.domain.booklibrary.usecase.UninstallBookUseCase
import io.github.alelk.pws.domain.booklibrary.usecase.UpdateInstalledBookUseCase
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.booklibrary.ImportBookBundleUseCase
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpTimeout
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.module

fun contentDeliveryModule(
    catalogUrls: List<String>,
    bundleVariant: String,
    keyProvider: ContentKeyProvider,
) = module {

    single {
        HttpClient(CIO) {
            install(HttpRedirect)
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 120_000
            }
        }
    }

    single {
        val sources = catalogUrls.mapIndexed { index, url ->
            ContentSource(name = "source-$index", catalogUrl = url, priority = index)
        }
        val prefs = androidContext().getSharedPreferences("pws_catalog_source", Context.MODE_PRIVATE)
        MultiSourceBookCatalogRepository(
            sources = sources,
            bundleVariant = bundleVariant,
            httpClient = get<HttpClient>(),
            preferredSourceStore = SharedPrefsPreferredCatalogSourceStore(prefs),
        )
    } bind BookCatalogRepository::class

    single { ImportBookBundleUseCase(get<BookContentWriter>(), get<kotlin.time.Clock>()) }

    single { BookImporterImpl(get<ImportBookBundleUseCase>()) }

    single {
        ImportBundleFromFileUseCase(
            context = androidContext(),
            importer = get<BookImporterImpl>(),
            keyProvider = keyProvider,
            telemetry = telemetry(),
        )
    }

    single {
        SeedBooksFromAssetsUseCase(
            context = androidContext(),
            installedBooks = get<InstalledBookReadRepository>(),
            importer = get<BookImporterImpl>(),
            keyProvider = keyProvider,
            telemetry = telemetry(),
        )
    }

    single {
        InstallBookUseCaseImpl(
            context = androidContext(),
            importer = get<BookImporterImpl>(),
            keyProvider = keyProvider,
            httpClient = get<HttpClient>(),
            telemetry = telemetry(),
        )
    } bind InstallBookUseCase::class

    single {
        UpdateInstalledBookUseCaseImpl(get<InstallBookUseCase>())
    } bind UpdateInstalledBookUseCase::class

    single {
        UninstallBookUseCaseImpl(get<BookContentWriter>())
    } bind UninstallBookUseCase::class
}

/**
 * Resolves the shell's [Telemetry] if one is bound, else falls back to [NoOpTelemetry]. Kept
 * optional so this module stays usable in tests and in shells that ship no telemetry provider.
 */
private fun org.koin.core.scope.Scope.telemetry(): Telemetry = getOrNull<Telemetry>() ?: NoOpTelemetry
