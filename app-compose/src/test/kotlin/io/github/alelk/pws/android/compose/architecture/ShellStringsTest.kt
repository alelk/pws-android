package io.github.alelk.pws.android.compose.architecture

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.io.File

/**
 * Rule: no `Toast.makeText(context, "literal", ...)` in `app-compose/src/main`; user-visible text of the
 * shell comes from string resources.
 * Why: a hardcoded literal is never translated (the app ships en/pl/ru/uk) and cannot be reviewed with
 * the other strings. Ratchet entries are `file:count`, so a new literal in an already listed file is red.
 *
 * See it red: add `Toast.makeText(context, "Hello", Toast.LENGTH_SHORT).show()` to any file in
 * `app-compose/src/main` and run `./gradlew :app-compose:testRuDebugUnitTest`, then revert.
 * Fixing a KNOWN literal without updating the count is red too.
 */
class ShellStringsTest :
  FunSpec({
    val sources = scanFiles("app-compose/src/main")

    test("shell toasts use string resources") {
      val actual =
        sources
          .mapNotNull { file ->
            val count = LITERAL_TOAST.findAll(file.code).count()
            if (count > 0) "${file.relativePath.removePrefix(SHELL_ROOT)}:$count" else null
          }.sorted()
      withClue("Actual violations:\n${actual.joinToString("\n")}") { actual shouldBe KNOWN_LITERAL_TOASTS }
    }

    test("every shell string exists in all shipped locales") {
      val res = File(REPO_ROOT, "app-compose/src/main/res")
      fun keys(dir: String): Set<String> {
        val xml = File(res, "$dir/strings.xml").readText()
        return STRING_NAME.findAll(xml).map { it.groupValues[1] }.toSet() - "app_name"
      }
      val english = keys("values")
      english.isNotEmpty() shouldBe true
      LOCALES.forEach { locale -> withClue("values-$locale") { keys("values-$locale") shouldBe english } }
    }

    test("every plural exists in all shipped locales, in every form of the language, with its number") {
      fun plurals(dir: String): Map<String, Map<String, String>> {
        val xml = File(REPO_ROOT, "app-compose/src/main/res/$dir/strings.xml").readText()
        return PLURALS.findAll(xml).associate { plural ->
          val forms = PLURAL_FORM.findAll(plural.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }
          plural.groupValues[1] to forms
        }
      }
      val english = plurals("values")
      english.isNotEmpty() shouldBe true
      val forms = mapOf("values" to setOf("one", "other")) + LOCALES.associate { "values-$it" to SLAVIC_FORMS }
      forms.forEach { (dir, expected) ->
        withClue(dir) {
          val actual = plurals(dir)
          actual.keys shouldBe english.keys
          actual.values.forEach { plural ->
            plural.keys shouldBe expected
            plural.values.filterNot { "%1\$d" in it }.shouldBeEmpty()
          }
        }
      }
    }

    test("the texts about a database that does not open: a place for the date where it is needed, and one word per concept") {
      WORDS_WITHOUT_DATABASE.forEach { (dir, words) ->
        val xml = File(REPO_ROOT, "app-compose/src/main/res/$dir/strings.xml").readText()
        val texts = STRING.findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }.filterKeys { it.startsWith("database_") }
        withClue(dir) {
          texts.size shouldBe DATABASE_TEXTS
          texts.filterValues { "%1\$s" in it }.keys shouldBe setOf("database_copy_found", "database_start_afresh_with_copy")
          listOf("database_copy_found", "database_start_afresh_with_copy", "database_start_afresh_without_copy").forEach { name ->
            withClue(name) { words.of.filterNot { texts.getValue(name).contains(it, ignoreCase = true) }.shouldBeEmpty() }
          }
          texts.filterValues { words.never.containsMatchIn(it) }.keys.shouldBeEmpty()
        }
      }
    }
  })

private val STRING_NAME = Regex("""<string\s+name="([^"]+)"""")

private val STRING = Regex("""<string\s+name="([^"]+)">(.*?)</string>""")

private const val DATABASE_TEXTS = 13

/** [of]: what the user loses or gets back, by the names of the tabs of pws-core `:features`; [never]: other words for the same. */
private class Words(val of: List<String>, val never: Regex)

private val WORDS_WITHOUT_DATABASE = mapOf(
  "values" to Words(listOf("favorites", "history", "tags", "edited songs"), Regex("(?iu)categor|label|bookmark|safety")),
  "values-ru" to Words(listOf("избранно", "истори", "категори", "отредактированны"), Regex("""(?iu)(?<!\p{L})тег|метк|закладк|страховочн""")),
  "values-uk" to Words(listOf("обран", "історі", "категорі", "відредагован"), Regex("""(?iu)(?<!\p{L})тег|мітк|закладк|вибран|страхов""")),
  "values-pl" to Words(listOf("ulubion", "histori", "kategori", "edytowan"), Regex("""(?iu)(?<!\p{L})tag|etykiet|zakładk|zbior|bezpieczeństwa""")),
)

private val PLURALS = Regex("""<plurals\s+name="([^"]+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL)
private val PLURAL_FORM = Regex("""<item\s+quantity="([^"]+)">(.*?)</item>""")

/** The forms Android asks for in Russian, Ukrainian and Polish; a missing one falls back to `other`. */
private val SLAVIC_FORMS = setOf("one", "few", "many", "other")

private val LOCALES = listOf("ru", "uk", "pl")

private const val SHELL_ROOT = "app-compose/src/main/kotlin/io/github/alelk/pws/android/compose/"

private val LITERAL_TOAST = Regex("""Toast\s*\.\s*makeText\(\s*[^,]+,\s*"""")

/** Only shrinks (G10). `file:count` of hardcoded toast texts. */
private val KNOWN_LITERAL_TOASTS: List<String> = emptyList()
