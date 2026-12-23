package io.github.alelk.pws.contentdelivery.mine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import br.com.colman.kotest.FeatureSpec
import br.com.colman.kotest.android.extensions.robolectric.RobolectricTest
import io.github.alelk.pws.contentdelivery.ContentKeyProvider
import io.github.alelk.pws.contentdelivery.bookImporter
import io.github.alelk.pws.contentdelivery.inMemoryPwsDb
import io.github.alelk.pws.contentdelivery.install.InstallBookUseCaseImpl
import io.github.alelk.pws.database.PwsDatabase
import io.github.alelk.pws.domain.booklibrary.model.BookCatalogEntry
import io.github.alelk.pws.domain.booklibrary.model.DownloadState
import io.github.alelk.pws.domain.core.Locale
import io.github.alelk.pws.domain.core.Version
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.kotest.assertions.withClue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.util.Collections
import kotlin.time.Duration.Companion.seconds

/**
 * Lock L4 (content-delivery half) of the domain refactoring (pws-core plan `2026-12-22_domain-refactoring`, README §5
 * way 2; DR6, step 11.2): a book install that the user cancels (the collector's job is cancelled mid-download) is NOT
 * a failure — `recordError` is not called, no `DownloadState.Error` is emitted, nothing is imported. Before 11.2
 * `InstallBookUseCaseImpl` caught `Exception` (a `CancellationException` included) and reported `book_install_failed`;
 * since 11.2 the steps run in the module helper `catchingFailure`, which rethrows a cancellation first.
 *
 * Robolectric (Context, in-memory Room): NOT RUN in the linux-arm64 sandbox (android-all cannot be downloaded);
 * proven on the Mac before the merge (README §7.5). Red-proof recipe (Mac, owed by 11.2): on the code before 11.2
 * (`git stash` of the `InstallBookUseCaseImpl` change) run `./gradlew :data:content-delivery:testDebugUnitTest --tests
 * '*CancellationInsideInstallTest'`, expect "telemetry errors after a cancelled install: expected [], was
 * [book_install_failed: …CancellationException…]"; the guard (a network failure IS reported) must stay green.
 */
@RobolectricTest(sdk = [34])
class CancellationInsideInstallTest :
  FeatureSpec({

    val entry = BookCatalogEntry(
      bookId = BookId.parse("Book-1"),
      locales = listOf(Locale.of("ru")),
      name = "Book Book-1",
      displayName = "Book Book-1",
      bundleVersion = Version(1, 0),
      downloadUrl = "https://example.test/Book-1-ru-1.0.book.yaml.gz.enc",
      fileSizeBytes = 100,
      checksum = "x",
      songCount = 1,
    )

    feature("L4: install cancelled by the user") {
      scenario("guard: a network failure is reported as an install failure") {
        runTest {
          val db = inMemoryPwsDb()
          val telemetry = RecordingTelemetry()
          val engine = MockEngine { throw java.io.IOException("connection reset") }
          val states = useCase(db, HttpClient(engine), telemetry).invoke(entry).toList()
          (states.last() is DownloadState.Error) shouldBe true
          telemetry.errors.size shouldBe 1
          db.close()
        }
      }

      // Real time, not runTest: the mock engine runs on Dispatchers.IO, so under runTest's virtual clock the
      // 10 s timeout below fires at once while the download is still starting (TimeoutCancellationException).
      scenario("a cancelled download reports nothing, emits no Error and imports nothing") {
        coroutineScope {
          val db = inMemoryPwsDb()
          val telemetry = RecordingTelemetry()
          val downloading = CompletableDeferred<Unit>()
          val engine = MockEngine {
            downloading.complete(Unit)
            awaitCancellation()
            @Suppress("UNREACHABLE_CODE")
            respond(ByteArray(0))
          }
          val states = Collections.synchronizedList(mutableListOf<DownloadState>())
          val job = launch { useCase(db, HttpClient(engine), telemetry).invoke(entry).collect { states += it } }
          withTimeout(10.seconds) { downloading.await() }
          job.cancel()
          job.join()
          withClue("telemetry errors after a cancelled install") { telemetry.errors shouldBe emptyList() }
          withClue("states after a cancelled install") { states.any { it is DownloadState.Error } shouldBe false }
          db.bookDao().getById(BookId.parse("Book-1")).shouldBeNull()
          db.close()
        }
      }
    }
  })

private fun useCase(db: PwsDatabase, client: HttpClient, telemetry: Telemetry) = InstallBookUseCaseImpl(
  context = ApplicationProvider.getApplicationContext<Context>(),
  importer = bookImporter(db),
  keyProvider = ContentKeyProvider { "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff" },
  httpClient = client,
  telemetry = telemetry,
)

/** Telemetry that records the reported errors. */
private class RecordingTelemetry : Telemetry {
  val errors: MutableList<String> = Collections.synchronizedList(mutableListOf())
  override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
    errors += "$message: $throwable"
  }
  override fun log(message: String) = Unit
  override fun event(name: String, params: Map<String, Any?>) = Unit
  override fun setUserProperty(key: String, value: String?) = Unit
}
