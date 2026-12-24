package io.github.alelk.pws.contentdelivery.install

import android.content.Context
import io.github.alelk.pws.contentdelivery.ContentKeyProvider
import io.github.alelk.pws.contentdelivery.catchingFailure
import io.github.alelk.pws.domain.booklibrary.model.BookInstallSource
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookReadRepository
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.github.alelk.pws.portable.serialization.BundleCrypto
import io.github.alelk.pws.portable.serialization.BundleSerializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Imports book bundles shipped inside the APK under `assets/seed-books/` on first launch.
 *
 * Only "preloaded" build variants carry these assets: a Gradle task downloads selected bundles from
 * the catalog at build time (see app-compose `generateSeedBundles<Variant>`). Universal/clean
 * variants have no such directory, so this use case is a fast no-op for them.
 *
 * Seeded books are marked [BookInstallSource.ASSET] → non-removable (enforced by
 * [UninstallBookUseCaseImpl]) and shown as "built-in" in the library UI.
 *
 * Idempotency is keyed by asset **file name**, which embeds the bundle version
 * (`{bookId}-{variant}-{version}.book.yaml.gz.enc`). A bundle is imported once and remembered in
 * [android.content.SharedPreferences]; it is therefore not re-imported on every launch, yet an APK
 * update that ships a **newer** bundle (new version → new file name) is picked up automatically.
 * A database without a single built-in is a new one, and everything is imported into it again ([seededHere]).
 * The importer itself preserves user edits and skips non-newer songs, so re-import is safe. It does make the songs of a book those of the
 * bundle, so an edition older than the installed one is left out: the songs that only the newer one has would go, and with them the user's
 * favorites and history. That book stays as it is, removable if it was; the bundle is marked like an imported one.
 */
class SeedBooksFromAssetsUseCase(
  private val context: Context,
  private val installedBooks: InstalledBookReadRepository,
  private val importer: BookImporterImpl,
  private val keyProvider: ContentKeyProvider,
  private val telemetry: Telemetry = NoOpTelemetry,
) {
  /**
   * Ensures preloaded bundles are imported.
   *
   * @return `true` if, after seeding, at least one built-in ([BookInstallSource.ASSET]) book
   *   exists — i.e. this is a preloaded build with content ready, so onboarding can be skipped.
   *   `false` for clean variants, or if seeding produced nothing (e.g. every bundle failed to
   *   decode) — in which case the normal empty-DB onboarding flow proceeds.
   */
  suspend operator fun invoke(): Boolean = withContext(Dispatchers.IO) {
    val names = catchingFailure { context.assets.list(SEED_DIR)?.toList() }
      .getOrNull().orEmpty()
      .filter { it.endsWith(BUNDLE_SUFFIX) }
    seedBundles(names) { name -> context.assets.open("$SEED_DIR/$name").use { it.readBytes() } }
  }

  /**
   * Core seeding logic, decoupled from `AssetManager` for testability. Imports each not-yet-seeded
   * bundle (by [names]) as a built-in book, reading its bytes lazily via [readBytes] only when an
   * import is actually needed. Returns whether any built-in book exists afterwards.
   */
  internal suspend fun seedBundles(names: List<String>, readBytes: (String) -> ByteArray): Boolean {
    if (names.isEmpty()) {
      // Clean variant (no seed assets). Report whether built-in content already exists — it
      // may have been seeded by a previous launch of a preloaded build.
      return installedBooks.existsBySource(BookInstallSource.ASSET)
    }

    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val marks = prefs.getStringSet(KEY_SEEDED, emptySet()).orEmpty()
    val seeded = seededHere(marks, installedBooks.existsBySource(BookInstallSource.ASSET)).toMutableSet()
    val key = BundleCrypto.keyFromHex(keyProvider.keyHex())

    for (name in names) {
      if (name in seeded) continue
      catchingFailure {
        // decodeBookAuto auto-detects encrypted vs plain-gzip — works for both release
        // (.enc, encrypted with the release key) and debug/localSeed bundles.
        val bundle = BundleSerializer.decodeBookAuto(readBytes(name), key)
        val installed = installedBooks.getByBookId(bundle.book.id)?.bundleVersion
        if (installed != null && installed > bundle.book.version) {
          Timber.i("Asset $name is older than the installed edition $installed of ${bundle.book.id}, left out")
        } else {
          importer.import(bundle, source = BookInstallSource.ASSET)
          Timber.i("Seeded built-in book ${bundle.book.id} from asset $name")
        }
      }.onSuccess {
        seeded += name
      }.onFailure {
        Timber.e(it, "Failed to seed built-in book from asset $name")
        // A failed seed leaves a preloaded build with no content — the user sees an empty
        // app. Worth a non-fatal even though the flow degrades gracefully.
        telemetry.recordError(
          it,
          "seed_book_failed",
          mapOf(TelemetryAttr.SOURCE to "asset", TelemetryAttr.STAGE to "decode_import"),
        )
      }
    }
    prefs.edit().putStringSet(KEY_SEEDED, seeded).apply()

    return installedBooks.existsBySource(BookInstallSource.ASSET)
  }

  companion object {
    private const val SEED_DIR = "seed-books"
    private const val BUNDLE_SUFFIX = ".book.yaml.gz.enc"
    private const val PREFS = "pws_seed_books"
    private const val KEY_SEEDED = "seeded_asset_names"
  }
}

/**
 * The marks of [SeedBooksFromAssetsUseCase] that hold for the present database. They live outside `pws.db` and outlive it ("start
 * afresh", a deleted file); a built-in cannot be uninstalled, so marks without a single built-in are about another database.
 */
internal fun seededHere(marks: Set<String>, hasBuiltIn: Boolean): Set<String> = if (hasBuiltIn) marks else emptySet()
