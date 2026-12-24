package io.github.alelk.pws.contentdelivery.install

import android.content.ContextWrapper
import android.content.SharedPreferences
import arrow.core.Either
import io.github.alelk.pws.contentdelivery.bookBundle
import io.github.alelk.pws.contentdelivery.portableBook
import io.github.alelk.pws.contentdelivery.portableSong
import io.github.alelk.pws.domain.booklibrary.model.BookContent
import io.github.alelk.pws.domain.booklibrary.model.BookInstallSource
import io.github.alelk.pws.domain.booklibrary.model.BookInstallSource.ASSET
import io.github.alelk.pws.domain.booklibrary.model.BookInstallSource.DOWNLOADED
import io.github.alelk.pws.domain.booklibrary.model.BookInstallSource.MIGRATION
import io.github.alelk.pws.domain.booklibrary.model.InstalledBook
import io.github.alelk.pws.domain.booklibrary.repository.BookContentWriter
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookReadRepository
import io.github.alelk.pws.domain.core.Version
import io.github.alelk.pws.domain.core.error.DomainError
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.core.ids.SongId
import io.github.alelk.pws.portable.booklibrary.ImportBookBundleUseCase
import io.github.alelk.pws.portable.model.SongNumber
import io.github.alelk.pws.portable.serialization.BundleSerializer
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.RandomSource
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.next
import java.lang.reflect.Proxy
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * A preinstalled book and the edition of it that the user has already installed.
 *
 * The mine: an update of the app brings an edition older than the one from the catalog. Installed over it, it takes away the songs that
 * only the newer one has, and with them the user's favorites and history of these songs.
 *
 * The database is a list here; the same on a real one: `SeedBooksFromAssetsUseCaseTest`.
 */
class SeedOlderEditionTest :
  FunSpec({
    test("a newer edition is installed, wherever it came from: the preinstalled one is not written over it") {
      BookInstallSource.entries.forEach { source ->
        withClue(source) {
          val phone = Phone(source to Version(3, 1))
          phone.launch(asset = Version(3, 0))
          phone.installs shouldBe emptyList()
          phone.book shouldBe (source to Version(3, 1))
        }
      }
    }

    test("versions are compared as numbers") {
      val phone = Phone(DOWNLOADED to Version(3, 10))
      phone.launch(asset = Version(3, 9))
      phone.book shouldBe (DOWNLOADED to Version(3, 10))
    }

    test("the pair: an older edition, or the same one, is installed and becomes built-in") {
      listOf(DOWNLOADED to Version(2, 9), MIGRATION to Version(1, 2), DOWNLOADED to Version(3, 0)).forEach { installed ->
        withClue(installed) {
          val phone = Phone(installed)
          phone.launch(asset = Version(3, 0)) shouldBe true
          phone.book shouldBe (ASSET to Version(3, 0))
        }
      }
    }

    test("the pair: a book that is not there is installed") {
      val phone = Phone(installed = null)
      phone.launch(asset = Version(3, 0)) shouldBe true
      phone.book shouldBe (ASSET to Version(3, 0))
    }

    test("an edition that was left out is not read again, and a later one that is newer is installed") {
      val phone = Phone(ASSET to Version(3, 1))
      phone.launch(asset = Version(3, 0))
      phone.launch(asset = Version(3, 0))
      phone.reads shouldBe 1

      phone.launch(asset = Version(3, 2))
      phone.book shouldBe (ASSET to Version(3, 2))
    }
  })

private val BOOK = BookId.parse("Book-1")

/** A phone with one book, or none; the marks of the seeding live from launch to launch. */
@OptIn(ExperimentalTime::class)
private class Phone(installed: Pair<BookInstallSource, Version>?) :
  InstalledBookReadRepository,
  BookContentWriter {
  var book: Pair<BookInstallSource, Version>? = installed
    private set
  val installs = mutableListOf<Version>()
  var reads = 0
    private set

  private val noTime = Instant.fromEpochMilliseconds(0)
  private val clock = object : Clock {
    override fun now(): Instant = noTime
  }
  private val seeding = SeedBooksFromAssetsUseCase(
    context = contextWith(marksInMemory()),
    installedBooks = this,
    importer = BookImporterImpl(ImportBookBundleUseCase(this, clock)),
    keyProvider = { "00".repeat(32) },
  )

  /** The app starts with the edition [asset] of the book in the APK. */
  suspend fun launch(asset: Version): Boolean = seeding.seedBundles(listOf("Book-1-debug-$asset.book.yaml.gz.enc")) {
    reads++
    bundle(asset)
  }

  override suspend fun getByBookId(bookId: BookId): InstalledBook? =
    book?.takeIf { bookId == BOOK }?.let { (source, version) -> InstalledBook(BOOK, source, noTime, version) }

  override suspend fun existsBySource(source: BookInstallSource): Boolean = book?.first == source

  override suspend fun install(content: BookContent, source: BookInstallSource, installedAt: Instant): Either<DomainError, Unit> {
    installs += content.book.version
    book = source to content.book.version
    return Either.Right(Unit)
  }

  override suspend fun uninstall(bookId: BookId): Either<DomainError, Unit> = error("nothing is uninstalled here")
}

private fun bundle(version: Version): ByteArray {
  val random = RandomSource.seeded(20261224L)
  val song = Arb.portableSong(id = Arb.constant(SongId(1L)), number = Arb.constant(SongNumber(BOOK, 1))).next(random)
  val book = Arb.portableBook(id = Arb.constant(BOOK), version = Arb.constant(version))
  return BundleSerializer.encodeGzip(Arb.bookBundle(book = book, songs = Arb.constant(listOf(song))).next(random))
}

/** Constructors of Android classes throw "not mocked" on a plain JVM, so the context is made without one. */
private fun contextWith(preferences: SharedPreferences): ContextWrapper {
  val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
  return (unsafe.allocateInstance(ContextOfTest::class.java) as ContextOfTest).also { it.preferences = preferences }
}

private class ContextOfTest : ContextWrapper(null) {
  lateinit var preferences: SharedPreferences

  override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = preferences
}

/** [SharedPreferences] with sets of strings only. */
private fun marksInMemory(): SharedPreferences {
  val sets = mutableMapOf<Any?, Any?>()
  val loader = SharedPreferences::class.java.classLoader
  val editor = Proxy.newProxyInstance(loader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
    when (method.name) {
      "putStringSet" -> proxy.also { sets[args[0]] = args[1] }
      "apply" -> null
      else -> throw UnsupportedOperationException(method.name)
    }
  }
  return Proxy.newProxyInstance(loader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
    when (method.name) {
      "getStringSet" -> sets[args[0]] ?: args[1]
      "edit" -> editor
      else -> throw UnsupportedOperationException(method.name)
    }
  } as SharedPreferences
}
