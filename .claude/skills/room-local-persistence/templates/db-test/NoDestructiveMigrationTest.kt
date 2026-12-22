package io.github.myorg.myapp.data.db.architecture

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.File

/**
 * Forbids `fallbackToDestructiveMigration` in every form (`...OnDowngrade`, `...From(...)`): the
 * call deletes the user's database instead of migrating it — on a single-copy, no-server store
 * that is permanent data loss dressed as a successful launch. Scans the production sources of
 * every module that builds or configures a `RoomDatabase.Builder` (the data module, DI, the shell);
 * test sources are excluded so that naming the forbidden call here is not a violation.
 *
 * Ratchet shape (architecture-fitness-tests): exact equality with [KNOWN_VIOLATIONS], which is
 * empty and may only shrink. The first test is the floor: a moved directory must not turn this
 * into a vacuous pass.
 */
class NoDestructiveMigrationTest :
    FunSpec({
        test("sources exist in every scanned module (guard against a vacuous pass)") {
            withClue("Expected at least one .kt file under ${SOURCE_DIRS.joinToString()}") {
                sources().isEmpty() shouldBe false
            }
            listOf("data/db/", "/di/src/", "/androidApp/src/").forEach { part ->
                withClue("module $part is scanned") {
                    sources().any { part in it.canonicalFile.invariantSeparatorsPath } shouldBe true
                }
            }
        }

        test("fallbackToDestructiveMigration is not used") {
            val actual =
                sources()
                    .filter { it.readText().contains(FORBIDDEN) }
                    .map { it.canonicalFile.relativeTo(File("../..").canonicalFile).invariantSeparatorsPath }
                    .toSortedSet()
            withClue("Found in:\n${actual.joinToString("\n")}") {
                actual shouldBe KNOWN_VIOLATIONS.toSortedSet()
            }
        }
    })

private const val FORBIDDEN = "fallbackToDestructiveMigration"

/** Ratchet — only ever shrinks; there are no violations. */
private val KNOWN_VIOLATIONS: Set<String> = emptySet()

/** Production code that can build or configure a `RoomDatabase.Builder`. Paths relative to this module. */
private val SOURCE_DIRS =
    listOf("src/commonMain/kotlin", "src/androidMain/kotlin", "src/jvmMain/kotlin") +
        listOf("commonMain", "androidMain", "jvmMain").map { "../../di/src/$it/kotlin" } +
        listOf("main", "debug", "release").map { "../../androidApp/src/$it/kotlin" }

private fun sources(): List<File> =
    SOURCE_DIRS
        .map { File(it) }
        .filter { it.isDirectory }
        .flatMap { it.walkTopDown().filter { file -> file.isFile && file.extension == "kt" } }

// Companion scan worth adding in the same file or next to it: `.build()` on a RoomDatabase.Builder
// and `Room.databaseBuilder` / `Room.inMemoryDatabaseBuilder` appear in production code ONLY inside
// DatabaseFactory.kt (and the per-target appDatabaseBuilder files). A second opener bypasses the
// version check and the snapshot — the whole protection rests on there being one door.
