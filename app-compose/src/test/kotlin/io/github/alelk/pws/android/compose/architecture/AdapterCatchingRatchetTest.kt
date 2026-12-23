package io.github.alelk.pws.android.compose.architecture

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import java.io.File

/**
 * Lock L6 (pws-android half) of the domain refactoring (pws-core plan `2026-12-22_domain-refactoring`, README §5
 * way 2; DR6): an adapter catches exceptions in exactly one helper per module, which rethrows `CancellationException`
 * first. A bare `runCatching` / `recoverCatching` / `mapCatching` / `Either.catch` / `catch (…: Exception|Throwable)` /
 * `.catch {` / `catch (_:` turns a cancelled operation into an error state, a toast and a telemetry failure. The
 * places are a closed map `file → (lines, category: reason)` compared by EXACT equality; step 11.2 shrank it to the
 * module helpers (`catchingFailure` of app-compose and of content-delivery) and the categories "Android lifecycle",
 * "telemetry", "RuStore SDK boundary", "library contract", "other", each rethrowing cancellation. The same regex runs
 * over pws-core adapters (`:domain` jvmTest `AdapterCatchingRatchetTest`).
 *
 * Scope (inventory 10.1 §2): `data/content-delivery/src/main` and every non-test source set of `app-compose`
 * (`main`, flavors, flavor × build type); comments stripped. Pure JVM — no Robolectric.
 * Floor: 21 lines in 11 files after 11.2 (was 28 lines in 14 files on 2026-12-22: app-compose 22, content-delivery 6).
 *
 * See it red: add `val x = runCatching { 1 }` to any file of `app-compose/src/main` and run
 * `./gradlew :app-compose:testRuDebugUnitTest --tests '*AdapterCatchingRatchetTest'`, then revert.
 */
class AdapterCatchingRatchetTest :
  FunSpec({
    val dirs = listOf("data/content-delivery/src/main") + appComposeSourceSets()
    val sources = scanFiles(*dirs.toTypedArray())
    val hits = sources.flatMap { file ->
      file.code.lines().filter { CATCHING.containsMatchIn(it) }.map { file.relativePath to it.trim() }
    }

    test("L6 guard: every source set is scanned and today's places are found (floor 21 lines)") {
      println("L6 android: sourceSets=$dirs files=${sources.size} lines=${hits.size}")
      REQUIRED_SOURCE_SETS.forEach {
        withClue("source set $it scanned") { (it in dirs) shouldBe true }
      }
      hits.size shouldBeGreaterThanOrEqual MIN_LINES
      // the module helpers are found by the same regex — the pattern is not blind
      listOf("app-compose/src/main", "data/content-delivery/src/main").forEach { dir ->
        withClue("helper catchingFailure of $dir found") {
          hits.any { it.first.startsWith(dir) && it.first.endsWith("/CatchingFailure.kt") } shouldBe true
        }
      }
    }

    test("L6: bare catching in pws-android adapters == KNOWN_ANDROID_CATCHING (exact)") {
      val actual = hits.groupingBy { it.first }.eachCount().toSortedMap()
      val expected = KNOWN_ANDROID_CATCHING.mapValues { it.value.first }.toSortedMap()
      val changed = actual.filter { (p, n) -> expected[p] != n }.map { (p, n) -> "$p: $n (known: ${expected[p] ?: 0})" }
      val vanished = expected.filterKeys { it !in actual }.map { (p, n) -> "$p: 0 (known: $n) — remove from KNOWN" }
      val lines = hits.joinToString("\n") { "${it.first}: ${it.second}" }
      withClue("differences:\n${(changed + vanished).joinToString("\n")}\nlines:\n$lines") {
        actual shouldBe expected
      }
    }
  })

private const val MIN_LINES = 21

private val REQUIRED_SOURCE_SETS = listOf("main", "rustore", "ru", "uk", "full").map { "app-compose/src/$it" }

/** The one regex of L6 (inventory 10.1 §2.1), the same as in pws-core. */
private val CATCHING = Regex(
  listOf(
    "runCatching",
    "recoverCatching",
    "mapCatching",
    """Either\.catch""",
    """catch \(.*: *(Exception|Throwable)\)""",
    """\.catch \{""",
    """catch \(_:""",
  ).joinToString("|"),
)

/** Every non-test source set of app-compose (main, flavors, variants), relative to the repository root. */
private fun appComposeSourceSets(): List<String> = File(REPO_ROOT, "app-compose/src").listFiles().orEmpty()
  .filter { it.isDirectory && !it.name.startsWith("test") && !it.name.startsWith("androidTest") }
  .map { "app-compose/src/${it.name}" }
  .sorted()

private const val APP = "app-compose/src/main/kotlin/io/github/alelk/pws/android/compose"
private const val RUSTORE = "app-compose/src/rustore/kotlin/io/github/alelk/pws/android/compose"
private const val CD = "data/content-delivery/src/main/kotlin/io/github/alelk/pws/contentdelivery"

private const val LIFECYCLE = "Android lifecycle"
private const val TELEMETRY = "telemetry"
private const val SDK = "RuStore SDK boundary"
private const val PORT = "port"
private const val LIBRARY = "library contract"
private const val OTHER = "other (not suspend / pure call)"
private const val RETHROWN = "catch CancellationException { throw } comes first"

/**
 * Only shrinks. `file -> (matching lines, "category: reason")`; adding an entry is an orchestrator decision.
 * After 11.2 (DR6) it is the two module helpers plus the places of the categories "Android lifecycle", "telemetry",
 * "RuStore SDK boundary", "library contract", "other" — each that wraps a suspend call rethrows cancellation first.
 */
private val KNOWN_ANDROID_CATCHING: Map<String, Pair<Int, String>> = mapOf(
  "$APP/CatchingFailure.kt" to
    (1 to "$PORT: module helper catchingFailure ($RETHROWN, then Exception -> Result.failure); backup/bundle ops"),
  "$APP/AndroidAppStartupTasks.kt" to
    (1 to "$LIFECYCLE: retryLegacyMigration -> telemetry non-fatal; $RETHROWN"),
  "$APP/PwsBackupAgent.kt" to
    (2 to "$LIFECYCLE: backup file parse (not suspend); restoreBackup (rethrows CancellationException in onFailure)"),
  "$APP/PwsComposeApplication.kt" to
    (1 to "$LIFECYCLE: flavorStartupTasks -> telemetry non-fatal; $RETHROWN"),
  "$APP/telemetry/AppMetricaTelemetry.kt" to
    (2 to "$TELEMETRY: SDK activation (Throwable: must not stop the app); setDataSendingEnabled (not suspend)"),
  "$RUSTORE/payment/LegacyRuStoreEntitlementStore.kt" to
    (3 to "$SDK: Flow.catch narrowed to IOException (a cancellation is rethrown); LocalDate.parse (not suspend) x2"),
  "$RUSTORE/payment/LegacySettingsImporter.kt" to
    (1 to "$OTHER: legacyPreferences.first() (DataStore, suspend) -> telemetry; $RETHROWN"),
  "$RUSTORE/payment/PaymentController.kt" to
    (5 to "$SDK: SDK calls (suspend; Throwable, $RETHROWN) -> PaymentError + telemetry; openAuthorization"),
  "$RUSTORE/payment/RuStorePaymentProvider.kt" to
    (3 to "$SDK: ProductPurchaseCancelled; coAwait (Throwable, $RETHROWN) -> Failed; proceedIntent (not suspend)"),
  "$CD/CatchingFailure.kt" to
    (1 to "$PORT: module helper catchingFailure ($RETHROWN, then Exception -> Result.failure); catalog/install/seed"),
  "$CD/install/InstallBookUseCaseImpl.kt" to
    (1 to "$LIBRARY: Flow.catch operator, safety net around the install steps; a cancellation is rethrown first"),
)
