package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.core.Color
import io.github.alelk.pws.domain.core.ids.TagId
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.Tag
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

/** [split]: the table "what to apply now / the rest" of plan 2026-12-23, step 17. */
class BackupSplitTest :
  FunSpec({

    test("every kind of record goes by its book; the tag of both books is in both halves") {
      val (part, rest) = OLD_PHONE.split(setOf(BOOK_1))
      assertSoftly {
        part?.records() shouldBe PART_OF_BOOK_1.records()
        rest?.records() shouldBe REST_OF_BOOK_2.records()
        part?.metadata shouldBe OLD_PHONE.metadata
        rest?.metadata shouldBe OLD_PHONE.metadata
      }
    }

    test("whatever is installed, the halves together are the whole and nothing but a tag's name is in both") {
      listOf(emptySet(), setOf(BOOK_1), setOf(BOOK_2), setOf(BOOK_1, BOOK_2)).forEach { installed ->
        val (part, rest) = OLD_PHONE.split(installed)
        val now = part?.records().orEmpty()
        val later = rest?.records().orEmpty()
        withClue("installed: $installed") {
          assertSoftly {
            (now + later).distinct().sorted() shouldBe OLD_PHONE.records()
            now.intersect(later.toSet()).filterNot { it in TAG_LINES }.size shouldBe 0
          }
        }
      }
    }

    test("a half without records is null") {
      assertSoftly {
        OLD_PHONE.split(setOf(BOOK_1, BOOK_2)).rest.shouldBeNull()
        REST_OF_BOOK_2.split(setOf(BOOK_1)).part.shouldBeNull()
        val empty = Backup(metadata = METADATA, favorites = emptyList(), settings = emptyMap())
        empty.split(setOf(BOOK_1)) shouldBe BackupSplit(null, null)
      }
    }

    test("splitting the rest again changes nothing") {
      REST_OF_BOOK_2.split(setOf(BOOK_1)).rest?.records() shouldBe REST_OF_BOOK_2.records()
    }

    test("a divided tag keeps its other fields") {
      val whole = Tag(TagId.parse("custom-00007"), "Mine", Color(1, 2, 3), 5, false, setOf(BOOK_1 no 1, BOOK_2 no 7))
      val (part, rest) = Backup(tags = listOf(whole)).split(setOf(BOOK_1))
      assertSoftly {
        listOf(part, rest).forEach { half ->
          half?.tags?.single()?.let { listOf(it.id, it.name, it.color, it.priority, it.predefined) } shouldBe
            listOf(whole.id, whole.name, whole.color, whole.priority, whole.predefined)
        }
        part?.tags?.single()?.songs shouldBe setOf(BOOK_1 no 1)
        rest?.tags?.single()?.songs shouldBe setOf(BOOK_2 no 7)
      }
    }
  })

/** Name and colour of a tag are needed on both sides. */
private val TAG_LINES = OLD_PHONE.tags.orEmpty().map { "tag ${it.name} ${it.color}" }
