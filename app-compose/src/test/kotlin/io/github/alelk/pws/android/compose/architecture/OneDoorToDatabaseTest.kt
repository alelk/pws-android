package io.github.alelk.pws.android.compose.architecture

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

/**
 * Lock L9 (plan 2026-12-23, step 20): there is one door to `pws.db` and to its passphrase. Who builds the database, opens a
 * database file, takes the passphrase or calls [io.github.alelk.pws.database.PwsDatabaseProvider] is in [DOORS] with a reason, and
 * how many times; compared by exact equality.
 * Why: the rules of the door (a failure is an answer; a new passphrase is made only without a database) do not hold for whoever
 * goes past it, and nothing fails: a second opener works until the day Keystore does not answer.
 *
 * See it red: call `PwsDatabaseProvider.getDatabase()` in `MainActivity`, and run
 * `./gradlew :app-compose:testRuDebugUnitTest --tests '*OneDoorToDatabaseTest'`, then revert.
 */
class OneDoorToDatabaseTest :
  FunSpec({
    val production = scanFiles("app-compose/src", "data").filter { it.isProduction() }

    fun users(what: Regex): Map<String, Int> = production.associate { it.relativePath.substringAfterLast('/') to what.findAll(it.code).count() }
      .filterValues { it > 0 }

    test("guard: every source set is scanned, and there is something at every door") {
      listOf("app-compose/src/main/", "app-compose/src/rustore/", "data/db-android/src/main/", "data/content-delivery/src/main/").forEach { dir ->
        withClue(dir) { production.any { it.relativePath.startsWith(dir) } shouldBe true }
      }
      DOORS.forEach { door -> withClue(door.what) { users(door.regex).size shouldBeGreaterThanOrEqual 1 } }
      DOORS.sumOf { users(it.regex).values.sum() } shouldBeGreaterThanOrEqual FLOOR
    }

    test("who stands at each door is known, with a reason") {
      DOORS.flatMap { it.known.values }.filter { (_, reason) -> reason.isBlank() }.shouldBeEmpty()
      assertSoftly {
        DOORS.forEach { door -> withClue(door.what) { users(door.regex) shouldBe door.known.mapValues { it.value.first } } }
      }
    }

    test("the passphrase is taken in one place") {
      users(TAKES_PASSPHRASE).values.sum() shouldBe 1
    }

    test("MainActivity.onCreate asks for nothing that opens the database before it shows the screen") {
      val beforeTheScreen = production.single { it.relativePath.endsWith("/MainActivity.kt") }.code
        .substringAfter("override fun onCreate(").substringBefore("setContent {")
      beforeTheScreen shouldContain "super.onCreate("
      NEED_DATABASE.filter { Regex("""\b$it\b""").containsMatchIn(beforeTheScreen) }.shouldBeEmpty()
    }

    test("the screen shown without a database asks for nothing that needs it, and takes nothing from Koin itself") {
      val screen = production.single { it.relativePath.endsWith("/DatabaseUnavailableScreen.kt") }.code
      screen shouldContain "fun DatabaseUnavailableScreen("
      (NEED_DATABASE + listOf("koin\\w*", "\\w+Repository")).filter { Regex("""\b$it\b""").containsMatchIn(screen) }.shouldBeEmpty()
      val branch = production.single { it.relativePath.endsWith("/MainActivity.kt") }.code
        .substringAfter("is DatabaseState.Failed ->").substringBefore("is DatabaseState.Broken ->")
      branch shouldContain "DatabaseUnavailableScreen("
      // the preferences, which are not in the database
      Regex("""\bget\b[^)]*\)""").findAll(branch).map { it.value }.toList() shouldBe listOf("get()")
    }
  })

private const val FLOOR = 12

private val TAKES_PASSPHRASE = Regex("""\bKeyManager\s*\.\s*\w+\(""")

/** What Koin makes over the repositories, so over `PwsDatabase`. */
private val NEED_DATABASE = listOf("BackupManager", "BackupFileActions", "BundleImportActions", "PwsDatabase", "PwsDatabaseProvider")

/** [known]: file name -> how many times, and why it may. */
private class Door(val what: String, val regex: Regex, val known: Map<String, Pair<Int, String>>)

private val DOORS = listOf(
  Door(
    "builds the database",
    Regex("""\bRoom\s*\.\s*(?:inMemoryDatabaseBuilder|databaseBuilder)\b"""),
    mapOf("PwsDatabaseProvider.kt" to (1 to "the only builder")),
  ),
  Door(
    "opens a database file with a driver",
    Regex("""\bSQL\w*Database\s*\.\s*(?:openDatabase|openOrCreateDatabase)\b|\bAndroidSQLiteDatabase\s*\.\s*open\w*|\bSupportOpenHelperFactory\("""),
    mapOf(
      "PwsDatabaseProvider.kt" to (1 to "the driver of Room"),
      "discardHalfCreatedDatabase.kt" to (1 to "`pws.db` has just failed to open: is there anything in it; inside the opening, by the same passphrase"),
      "openReadOnlyDatabase.kt" to (2 to "databases of older versions, read-only: plain SQLite, then SQLCipher"),
    ),
  ),
  Door(
    "takes the passphrase",
    TAKES_PASSPHRASE,
    mapOf("PwsDatabaseProvider.kt" to (1 to "to open `pws.db`; the legacy migration takes it from the opener")),
  ),
  Door(
    "decides about the passphrase",
    Regex("""(?<!class )\bDatabaseKeys\("""),
    mapOf("KeyManager.kt" to (1 to "the Android side of DatabaseKeys")),
  ),
  Door(
    "reads Keystore or the passphrase of older versions",
    Regex(""""AndroidKeyStore"|\bEncryptedSharedPreferences\s*\.\s*create\b|\bMasterKey\s*\.\s*Builder\b"""),
    mapOf("KeyManager.kt" to (2 to "the Android side of DatabaseKeys; `MasterKey.Builder` would make a new key over the old one")),
  ),
  Door(
    "decides how the database is opened",
    Regex("""(?<!class )\bDatabaseOpener\("""),
    mapOf("PwsDatabaseProvider.kt" to (1 to "one per process")),
  ),
  Door(
    "calls PwsDatabaseProvider",
    Regex("""\bPwsDatabaseProvider\s*\.\s*\w+"""),
    mapOf(
      "DatabaseModule.kt" to (1 to "`single<PwsDatabase>`: everybody else gets the open database from Koin"),
      "StartupModule.kt" to
        (5 to "the steps of DatabaseStartup: is there a file, open, set it aside, the legacy migration; is it open - for PendingRestore"),
      "AndroidAppStartupTasks.kt" to (2 to "the legacy migration after a book is installed"),
      "KeyManager.kt" to (1 to "only the file name"),
    ),
  ),
)
