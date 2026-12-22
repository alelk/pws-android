package io.github.myorg.myapp.features.conventions

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.shouldBe

/**
 * «Undo» once. The undo capsule has a button of its own ([BUTTON]), so the message beside it says only
 * what was just done — «Approved», «Accepted». A message «Accepted · Undo» drew the word twice.
 *
 * Convention: every capsule message key ends in `_undo`; the button is the one key [BUTTON].
 */
class UndoWordsTest :
    FunSpec({
        UNDO_WORD.forEach { (locale, word) ->
            test("no message of an undo capsule repeats the button's «$word» ($locale)") {
                val all = readValues(locale).filterNot { it.inPlurals }.associate { it.key to it.text }
                val messages = all.filterKeys { it.endsWith("_undo") && it != BUTTON }
                // A wrong folder or a renamed suffix would pass by finding nothing.
                messages.keys shouldHaveAtLeastSize MIN_MESSAGES
                messages
                    .filterValues { word in it }
                    .keys
                    .sorted()
                    .shouldBeEmpty()
                all[BUTTON] shouldBe word
            }
        }
    })

private const val BUTTON = "common_undo"
private const val MIN_MESSAGES = 3
private val UNDO_WORD = mapOf("values" to "Undo", "values-ru" to "Отменить")
