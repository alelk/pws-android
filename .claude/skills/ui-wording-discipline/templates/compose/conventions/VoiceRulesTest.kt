package io.github.myorg.myapp.features.conventions

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe

/**
 * One voice per locale (`docs/40-frontend/ui-words.md` §Voice; the decision record that chose the address form).
 *
 * Each string is written by someone following the nearest example; fifty strings in the wrong
 * register pass review one diff at a time. So the voice is a build check over resource **values**
 * (`<string>` and `<plurals><item>`); key names and XML comments are prose for developers.
 *
 * Rules are per locale: [universalRules] applies to every checked locale, [BY_LOCALE] adds the grammar of
 * one language. A locale absent from [CHECKED_LOCALES] is unchecked — say so in the word list.
 *
 * [KNOWN_EXCEPTIONS] («locale:key» → reason) is compared with the facts **by exact equality**: it fails
 * on a new violation and on a fixed one still listed. It only shrinks.
 */
class VoiceRulesTest :
    FunSpec({
        val values = CHECKED_LOCALES.associateWith(::readValues)

        // Vacuity guard: a wrong working directory or a broken parse would make every rule green.
        test("every checked locale is found and read") {
            values.forEach { (locale, list) -> withClue(locale) { list.size shouldBeGreaterThan MIN_EXPECTED_VALUES } }
        }

        CHECKED_LOCALES.forEach { locale ->
            rulesOf(locale).forEach { rule ->
                test("$locale — ${rule.name}") {
                    val found = rule.violations(locale, values.getValue(locale)).filterNot { it.id in KNOWN_EXCEPTIONS }
                    withClue(found.joinToString("\n")) { found.map { it.toString() }.shouldBeEmpty() }
                }
            }
        }

        // A restricted audience reads only its own words. Scoped by key prefix, with a floor so a renamed
        // prefix cannot empty the rule.
        AUDIENCES.forEach { audience ->
            test("${audience.prefix}* — the audience's words, and none of the forbidden ones") {
                values.forEach { (locale, list) ->
                    val scoped = list.filter { it.key.startsWith(audience.prefix) }
                    withClue("$locale floor") { scoped.size shouldBeGreaterThan audience.minStrings }
                    val forbidden = audience.forbidden[locale] ?: return@forEach
                    val found = scoped.filter { forbidden.containsMatchIn(it.text) }.map { "$locale ${it.key}: ${it.text}" }
                    withClue(found.joinToString("\n")) { found.shouldBeEmpty() }
                }
            }
        }

        test("KNOWN_EXCEPTIONS is exactly the set of keys that break a rule") {
            val ids =
                CHECKED_LOCALES
                    .flatMap { locale -> rulesOf(locale).flatMap { it.violations(locale, values.getValue(locale)) } }
                    .map { it.id }
                    .toSortedSet()
            ids shouldBe KNOWN_EXCEPTIONS.keys.toSortedSet()
        }
    })

/** Keys the rules catch by mistake, or not yet rewritten — «locale:key» to its reason in words. Only shrinks. */
private val KNOWN_EXCEPTIONS: Map<String, String> = emptyMap()

private val CHECKED_LOCALES = listOf("values", "values-ru")
private const val MIN_EXPECTED_VALUES = 300

private data class Violation(
    val locale: String,
    val key: String,
    val fragment: String,
) {
    val id: String get() = "$locale:$key"

    override fun toString(): String = "$locale $key: $fragment"
}

private class VoiceRule(
    val name: String,
    private val pattern: Regex,
    private val stringsOnly: Boolean = false,
    private val allowed: (MatchResult) -> Boolean = { false },
) {
    fun violations(
        locale: String,
        values: List<ResourceValue>,
    ): List<Violation> =
        values
            .filterNot { stringsOnly && it.inPlurals }
            .flatMap { value ->
                pattern.findAll(value.text).filterNot(allowed).map { Violation(locale, value.key, it.value) }
            }
}

private fun rulesOf(locale: String): List<VoiceRule> = universalRules(locale) + BY_LOCALE[locale].orEmpty()

/** Rules whose meaning is the same in every language; the word pattern is the locale's alphabet. */
private fun universalRules(locale: String): List<VoiceRule> {
    val word = WORD_CHARS[locale] ?: "a-z"
    return listOf(
        VoiceRule(
            "a number before a word is a plural resource, not «%1\$d items»",
            Regex("%\\d\\\$d\\s+([$word]+)", RegexOption.IGNORE_CASE),
            stringsOnly = true,
            allowed = { it.groupValues[1].lowercase() in NUMBER_NEIGHBOURS[locale].orEmpty() },
        ),
        VoiceRule("no dates in digits («24.09») — the date formatter formats them", Regex("\\d{1,2}\\.\\d{2}")),
        VoiceRule("no stubs of features that do not exist", STUBS[locale] ?: Regex("(?!)")),
    )
}

private val WORD_CHARS = mapOf("values" to "a-z", "values-ru" to "а-яё")

/** Invariant words a bare number may precede: units and prepositions that do not inflect. */
private val NUMBER_NEIGHBOURS =
    mapOf(
        "values" to setOf("of", "min", "h", "s", "to"),
        "values-ru" to setOf("из", "мин", "ч", "сек", "до", "на"),
    )

private val STUBS =
    mapOf(
        "values" to Regex("coming soon|will open later", RegexOption.IGNORE_CASE),
        "values-ru" to Regex("скоро появится|откроется позже", RegexOption.IGNORE_CASE),
    )

private const val CYR = "а-яё"

/**
 * The grammar of one language. Worked example: Russian with the informal address to every signed-in
 * reader (impersonal before sign-in). Cyrillic needs explicit lookarounds — `\b` does not treat it as
 * word characters in every engine.
 */
private val BY_LOCALE: Map<String, List<VoiceRule>> =
    mapOf(
        "values" to
            listOf(
                VoiceRule("no «please»", Regex("\\bplease\\b", RegexOption.IGNORE_CASE)),
                VoiceRule("no bare «OK» on a control — a verb and its result", Regex("^OK$")),
                VoiceRule("the word list's «do not write»", Regex("\\btutor\\b|\\bparticipant", RegexOption.IGNORE_CASE)),
            ),
        "values-ru" to
            listOf(
                VoiceRule(
                    "no formal pronouns: the reader is addressed informally, before sign-in impersonally",
                    Regex("(?<![$CYR])(вы|вас|вам|вами|ваш[$CYR]*)(?![$CYR])", RegexOption.IGNORE_CASE),
                ),
                VoiceRule(
                    "no formal imperatives («-ите / -йте / -ьте»)",
                    Regex("(?<![$CYR])[$CYR]+(ите|йте|ьте)(?![$CYR])", RegexOption.IGNORE_CASE),
                ),
                VoiceRule(
                    "the assistant is «AI», not the local acronym",
                    // Case-sensitive on purpose: lower-case «ии» is an ordinary word ending.
                    Regex("(?<![А-ЯЁ$CYR])ИИ(?![А-ЯЁ$CYR])"),
                ),
                VoiceRule(
                    "no gendered past tense after a name placeholder («%1\$s создал»)",
                    Regex("%\\d\\\$s\\s+[$CYR]+л(?![$CYR])", RegexOption.IGNORE_CASE),
                ),
                VoiceRule(
                    "no gendered past tense after the informal pronoun («Ты потратил»)",
                    Regex("(?<![$CYR])[Тт]ы\\s+[$CYR]+л(?![$CYR])"),
                ),
                VoiceRule("no «пожалуйста»", Regex("пожалуйста", RegexOption.IGNORE_CASE)),
            ),
    )

/** A restricted audience: its key prefix, a floor, and the words it never reads, per locale. */
private class Audience(
    val prefix: String,
    val minStrings: Int,
    val forbidden: Map<String, Regex>,
)

private val AUDIENCES =
    listOf(
        Audience(
            prefix = "shared_screen_",
            minStrings = 10,
            forbidden =
                mapOf(
                    "values" to Regex("assignee|assigned|mode|participant|kiosk|tablet", RegexOption.IGNORE_CASE),
                    "values-ru" to Regex("исполнител|назнач|режим|участник|киоск|планшет", RegexOption.IGNORE_CASE),
                ),
        ),
    )
