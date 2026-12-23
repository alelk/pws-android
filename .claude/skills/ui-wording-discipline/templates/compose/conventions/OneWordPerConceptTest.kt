package io.github.myorg.myapp.features.conventions

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * One concept — one word (the mine of a rename pass: «a word changed in three places of four»).
 *
 * A rename leaves the old key alive, the old screen rendering and every voice rule satisfied — both
 * words are allowed. So this test checks **where a word may come from**, not the word itself:
 *
 * - the scanned locale carries none of the closed list of synonyms ([SYNONYMS] — the word list's
 *   «do not write» column);
 * - the old keys of every renamed concept are gone from **every** locale ([REMOVED_KEYS]);
 * - each concept's key family is read only by its owner file ([OWNERS]) — a second reader is a
 *   second place a word can drift;
 * - a value of the one set is not written again under another key ([ONE_SET_VALUES]);
 * - the empty-pass guard: resources and sources are found, each family's title key exists, and each
 *   wording function is called from at least [MIN_WORDING_CALLS] places.
 *
 * [KNOWN_LATER] (key → the stage that replaces it) is compared with the facts by exact equality: it
 * fails on a new synonym and on one already fixed but still listed. It only shrinks.
 *
 * Red proof (record in the rename stage's notes): run on the commit before the rename — synonyms,
 * removed keys, duplicated values and the missing title key fail. The readers checks pass on old code
 * by construction (the family has no keys yet); prove them by importing a family key in an unrelated
 * screen, see file:line in the failure, revert.
 */
class OneWordPerConceptTest :
    FunSpec({
        val scanned = readValues(SCANNED_LOCALE)
        val byLocale = ALL_LOCALES.associateWith(::readValues)
        val code = sources()

        test("resources and sources are found and read") {
            byLocale.forEach { (locale, values) ->
                withClue(locale) { values.size shouldBeGreaterThanOrEqual MIN_EXPECTED_VALUES }
            }
            code.size shouldBeGreaterThanOrEqual MIN_EXPECTED_SOURCES
        }

        test("$SCANNED_LOCALE carries none of the closed list of synonyms") {
            val found = synonymsIn(scanned).filterNot { it.key in KNOWN_LATER }
            withClue(found.joinToString("\n")) { found.map { it.toString() }.shouldBeEmpty() }
        }

        test("KNOWN_LATER is exactly the set of keys still carrying a synonym") {
            synonymsIn(scanned).map { it.key }.toSortedSet() shouldBe KNOWN_LATER.keys.toSortedSet()
        }

        test("the old keys of renamed concepts are gone from every locale") {
            val found =
                byLocale.flatMap { (locale, values) ->
                    values
                        .map { it.key }
                        .distinct()
                        .filter { key -> REMOVED_KEYS.any { it.matches(key) } }
                        .map { "$locale: $it" }
                }
            withClue(found.joinToString("\n")) { found.shouldBeEmpty() }
        }

        OWNERS.forEach { owner ->
            test("${owner.family} is read only by ${owner.file}") {
                val found = readersOf(code, owner.family).filterNot { it.first.endsWith(owner.file) }
                withClue(found.joinToString("\n") { "${it.first}:${it.second}" }) { found.shouldBeEmpty() }
            }
        }

        test("a value of the one set is not written again under another key") {
            val found =
                scanned
                    .filterNot { value -> OWNERS.any { it.family.containsMatchIn(value.key) } }
                    .filter { it.text in ONE_SET_VALUES }
                    .map { it.toString() }
            withClue(found.joinToString("\n")) { found.shouldBeEmpty() }
        }

        // Empty-pass guard: a renamed key or file would turn every rule above green by finding nothing.
        test("each family's title exists and each wording function is called from enough places") {
            OWNERS.forEach { owner ->
                withClue(owner.titleKey) { scanned.firstOrNull { it.key == owner.titleKey } shouldNotBe null }
                val calls =
                    code
                        .filterNot { it.key.endsWith(owner.file) }
                        .values
                        .sumOf { text -> owner.calls.findAll(text).count() }
                withClue(owner.file) { calls shouldBeGreaterThanOrEqual MIN_WORDING_CALLS }
            }
        }
    })

/** The locale whose values carry the synonyms (the one the word list's «do not write» column is written in). */
private const val SCANNED_LOCALE = "values"

/** The word list's «do not write» for the concepts this product has renamed. Closed; edit with the word list. */
private val SYNONYMS =
    listOf(
        "Who accepts",
        "How work is accepted",
        "Trust level",
        "Approval mode",
        "Waiting for review",
        "Pending decision",
    )

/** Keys still carrying a synonym, each with the stage that replaces it. Only shrinks. */
private val KNOWN_LATER: Map<String, String> = emptyMap()

/** The keys of the old namings — every set of values and every old title. Absent from every locale. */
private val REMOVED_KEYS =
    listOf(
        Regex("review_mode_.*"),
        Regex("item_review_.*"),
        Regex("settings_review_mode"),
        Regex("item_criteria_title"),
    )

/** A concept's key family, the one file allowed to read it, its title key and how a call to it looks. */
private data class Owner(
    val family: Regex,
    val file: String,
    val titleKey: String,
    val calls: Regex,
)

private val OWNERS =
    listOf(
        Owner(
            family = Regex("""\bapproval_who_\w+"""),
            file = "components/approval/ApprovalModeWording.kt",
            titleKey = "approval_who_title",
            calls = Regex("""\bApprovalModeWording\.\w+"""),
        ),
    )

/** Values of the one set worth guarding. Leave out one-word values that are also ordinary words elsewhere. */
private val ONE_SET_VALUES =
    setOf("No check", "AI advises, a person decides", "AI advises", "AI decides on its own", "AI decides")

private const val MIN_EXPECTED_VALUES = 300
private const val MIN_EXPECTED_SOURCES = 100
private const val MIN_WORDING_CALLS = 5

private fun synonymsIn(values: List<ResourceValue>): List<ResourceValue> =
    values.filter { value -> SYNONYMS.any { value.text.contains(it, ignoreCase = true) } }
