package io.github.alelk.pws.database.support

import android.database.Cursor
import io.github.alelk.pws.database.LegacyKind
import io.github.alelk.pws.database.MigrationDbSource
import io.github.alelk.pws.database.getUserData
import io.github.alelk.pws.domain.core.BibleRef
import io.github.alelk.pws.domain.core.Color
import io.github.alelk.pws.domain.core.Year
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.core.ids.TagId
import io.github.alelk.pws.domain.person.Person
import io.github.alelk.pws.domain.song.model.SongUserEdit
import io.github.alelk.pws.domain.tonality.Tonality
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.backup.split
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.SongNumber
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.datetime.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import io.github.alelk.pws.domain.core.SongNumber as DomainSongNumber

/**
 * Lock L10 (plan 2026-12-23, step 21): the user's records of an old database -> `Backup`, every kind.
 *
 * The mine: on the way to the common restore a kind of records, or a field of one, is lost - and the database is already in
 * quarantine, where nobody reads it any more.
 *
 * The readers of old databases are the real ones, over [OldDatabase].
 */
class LegacyUserDataTest :
  FunSpec({

    context("favorites and history") {
      test("favorites come in the order of the user, from every version") {
        everyVersion { version ->
          val favorites = listOf("PV800#3", "PV3300#2", "PV800#1")
          val old = OldDatabase(version, songs = favorites.map { OldSong(listOf(it)) }, favorites = favorites)
          old.userData().backup.favorites.orEmpty().map { "${it.bookId}#${it.number}" } shouldContainExactly favorites
        }
      }

      test("every view comes with its time, two views of one song are two, from every version") {
        everyVersion { version ->
          val old = OldDatabase(
            version,
            songs = listOf(OldSong(listOf("PV3300#1")), OldSong(listOf("PV800#3"))),
            history = listOf("PV3300#1" to "2025-02-25 18:03:02", "PV800#3" to "2025-10-29 18:25:04.412076", "PV3300#1" to "2025-10-30 09:05:00.5"),
          )
          old.userData().backup.history.orEmpty() shouldContainExactlyInAnyOrder listOf(
            Backup.HistoryEntry(number("PV3300#1"), LocalDateTime.parse("2025-02-25T18:03:02")),
            Backup.HistoryEntry(number("PV800#3"), LocalDateTime.parse("2025-10-29T18:25:04.412076")),
            Backup.HistoryEntry(number("PV3300#1"), LocalDateTime.parse("2025-10-30T09:05:00.5")),
          )
        }
      }
    }

    context("edited songs") {
      test("an edit comes with every field of the song: what a Backup does not have, the restore makes empty") {
        versionsWithEdits { version ->
          val song = OldSong(
            numbers = listOf("PV3300#1"),
            lyric = "1.\nThe lyric of the user\n\n[Припев]",
            isEdited = true,
            name = "The title of the user",
            author = "Роберт Ловри",
            translator = "И. С. Проханов",
            composer = "E. Gebhardt",
            tonalities = "B-flat major;e minor",
            year = "1890",
            bibleRef = "Ин. 3:16",
          )
          OldDatabase(version, songs = listOf(song)).edits() shouldBe mapOf(
            "PV3300#1" to SongUserEdit(
              name = song.name,
              lyric = song.lyric,
              tonalities = listOf(Tonality.B_FLAT_MAJOR, Tonality.E_MINOR),
              author = Person("Роберт Ловри"),
              translator = Person("И. С. Проханов"),
              composer = Person("E. Gebhardt"),
              bibleRef = BibleRef("Ин. 3:16"),
              year = Year(1890),
            ),
          )
        }
      }

      test("an empty field is no value, and the edit is not lost because of it (M9)") {
        versionsWithEdits { version ->
          listOf("", " ", null).forEach { empty ->
            val song = OldSong(
              numbers = listOf("PV3300#1"),
              isEdited = true,
              author = empty,
              translator = empty,
              composer = empty,
              tonalities = empty,
              year = empty,
              bibleRef = empty,
            )
            withClue("empty is ${empty?.let { "'$it'" }}") {
              OldDatabase(version, songs = listOf(song)).edits() shouldBe mapOf("PV3300#1" to SongUserEdit(song.name, song.lyric, tonalities = emptyList()))
            }
          }
        }
      }

      test("an unknown tonality or year is left out, the edit and the known tonalities come (M9)") {
        versionsWithEdits { version ->
          val song = OldSong(listOf("PV3300#1"), isEdited = true, tonalities = "c major;h minor;;f major", year = "XIX")
          OldDatabase(version, songs = listOf(song)).edits() shouldBe
            mapOf("PV3300#1" to SongUserEdit(song.name, song.lyric, tonalities = listOf(Tonality.C_MAJOR, Tonality.F_MAJOR)))
        }
      }

      test("a song of two books is listed under each number: a part of a Backup goes by one number") {
        versionsWithEdits { version ->
          val songs = listOf(OldSong(listOf("PV3300#3", "PV800#4"), isEdited = true), OldSong(listOf("PV3300#5")))
          val backup = OldDatabase(version, songs = songs).userData().backup
          backup.songs.orEmpty().map { it.number } shouldContainExactlyInAnyOrder listOf(number("PV3300#3"), number("PV800#4"))
        }
      }
    }

    context("tags") {
      test("the user's tag comes with its colour and songs and goes to the end of the list") {
        versionsWithTags { version ->
          val songs = listOf("PV3300#1", "PV3300#2", "PV800#3")
          val tag = OldTag("custom-00007", "Мои любимые", color = "#6DC950", songs = songs)
          val old = OldDatabase(version, songs = songs.map { OldSong(listOf(it)) }, tags = listOf(tag))
          old.tags() shouldContainExactly
            listOf(TagRecord("Мои любимые", Color.parse("#6dc950"), priority = 1000, isPredefined = false, songs = songs.map(::number).toSet()))
        }
      }

      test("a built-in tag comes with its id: by its name it could be taken for the user's") {
        versionsWithTags { version ->
          val tag = OldTag("prayer", "Молитвенные", color = "#ff7474", isPredefined = true, priority = 2, songs = listOf("PV3300#1"))
          val old = OldDatabase(version, songs = listOf(OldSong(listOf("PV3300#1"))), tags = listOf(tag))
          old.userData().backup.tags.orEmpty().map { it.id } shouldContainExactly listOf(TagId.parse("prayer"))
          old.tags() shouldContainExactly
            listOf(TagRecord("Молитвенные", Color.parse("#ff7474"), priority = 0, isPredefined = true, songs = setOf(number("PV3300#1"))))
        }
      }

      test("a tag without songs comes too, the user's and a built-in one") {
        VERSIONS.filter { it >= FIRST_VERSION_OF_2X }.forEach { version ->
          val tags = listOf(OldTag("custom-00001", "Empty"), OldTag("prayer", "Молитвенные", isPredefined = true))
          withClue("version $version") {
            OldDatabase(version, tags = tags).tags().associate { it.name to it.songs } shouldBe tags.associate { it.name to emptySet() }
          }
        }
      }
    }

    context("books") {
      test("nothing is said about a book: priority 0 is what a book without songs is shipped with, not a choice of the user") {
        everyVersion { version ->
          val old = OldDatabase(version, songs = listOf(OldSong(listOf("PV3300#1"))), priorities = mapOf("PV3300" to 40, "Gusli" to 0))
          old.userData().backup.bookPreferences.orEmpty().shouldBeEmpty()
        }
      }

      test("the pair: a book with songs that the user has disabled is disabled when it comes from the old database itself") {
        VERSIONS.filter { it >= FIRST_VERSION_OF_2X }.forEach { version ->
          val songs = listOf(OldSong(listOf("PV3300#1")), OldSong(listOf("PV800#1")))
          val old = OldDatabase(version, songs = songs, priorities = mapOf("PV3300" to 40, "PV800" to 0, "Gusli" to 0))
          withClue("version $version") {
            PwsDb2xDataProvider(old).getBooks().getOrThrow().associate { it.book.id.identifier to it.bookStatistic.priority } shouldBe
              mapOf("PV3300" to 40, "PV800" to 0)
          }
        }
      }
    }

    context("nothing is lost silently") {
      test("records of a book that is not installed wait for it, every kind") {
        versionsWithTags { version ->
          val (part, rest) = everyKind(version).userData().backup.split(installed = setOf(BookId.parse("PV3300"))) { setOf(1) }
          part.shouldNotBeNull().numbersByKind() shouldBe KINDS.associateWith { setOf(number("PV3300#1")) }
          rest.shouldNotBeNull().numbersByKind() shouldBe KINDS.associateWith { setOf(number("PV800#3")) }
        }
      }

      test("a Backup is read from its file as it was written") {
        versionsWithTags { version ->
          val backup = everyKind(version).userData().backup
          val reading = BackupService().run { read(writeAsString(backup)) }
          reading.skipped shouldBe emptyMap()
          reading.backup shouldBe backup
        }
      }

      test("whatever the user has typed is read from the file as it was") {
        TYPED.forEach { typed ->
          withClue(typed.map { it.code.toString(16) }) {
            val songs = listOf(OldSong(listOf("PV3300#1"), lyric = typed, isEdited = true, name = typed, author = typed, bibleRef = typed))
            val tags = listOf(OldTag("custom-00001", typed, songs = listOf("PV3300#1")))
            val backup = OldDatabase(13, songs = songs, tags = tags).userData().backup
            val reading = BackupService().run { read(writeAsString(backup)) }
            reading.skipped shouldBe emptyMap()
            reading.backup shouldBe backup
          }
        }
      }

      test("a record that cannot be read does not cost the others, and is counted under its kind") {
        versionsWithTags { version ->
          val userData = everyKind(version, bad = "PV3300#0").userData()
          userData.backup.numbersByKind() shouldBe KINDS.associateWith { setOf(number("PV3300#1"), number("PV800#3")) }
          userData.skipped shouldBe LegacyKind.entries.associateWith { 1 }
          everyKind(version).userData().skipped shouldBe emptyMap()
        }
      }

      test("a cancellation is not an unreadable record or kind, wherever it comes from") {
        val thrown = CancellationException("left")
        versionsWithTags { version ->
          val old = everyKind(version)
          val whileReading = listOf(old.withCursor { throw thrown }, old.withCursor { it.throwingAtRow(thrown) })
          whileReading.map { it.reader() }.forEach { reader ->
            val kinds = listOf<suspend (PwsDbDataProvider) -> Result<*>>(
              { it.getBooks() },
              { it.getFavorites() },
              { it.getHistory() },
              { it.getEditedSongs() },
              { it.getTags() },
            )
            kinds.forEach { read -> shouldThrow<CancellationException> { read(reader) } }
          }
        }
      }

      test("a kind that cannot be read: the others come, and it is said that this is not all") {
        assertSoftly {
          versionsWithTags { version ->
            val songs = if (version < FIRST_VERSION_OF_2X) "psalms" to setOf("songs") else "songs" to setOf("songs", "tags")
            val lostWithTable = listOf("favorites", "history", "tags").associateWith { setOf(it) } + songs
            lostWithTable.forEach { (table, lost) ->
              withClue(table) {
                val userData = everyKind(version, damagedTable = table).userData()
                userData.failure.shouldNotBeNull()
                userData.backup.numbersByKind() shouldBe
                  KINDS.associateWith { if (it in lost) emptySet() else setOf(number("PV3300#1"), number("PV800#3")) }
              }
            }
          }
        }
      }

      test("the pair: a kind that an old version did not have is not a failure, nor are its books, which cannot be read") {
        everyVersion { version ->
          val old = everyKind(version)
          old.reader().getBooks().isSuccess shouldBe (version in VERSIONS_WITH_EDITS)
          val userData = old.userData()
          userData.failure.shouldBeNull()
          userData.backup.numbersByKind().filterValues { it.isEmpty() }.keys shouldBe
            setOfNotNull("songs".takeIf { version !in VERSIONS_WITH_EDITS }, "tags".takeIf { version !in VERSIONS_WITH_TAGS })
        }
      }
    }
  })

/** Every schema the migration reads. */
private val VERSIONS = (1..13).toList()
private val VERSIONS_WITH_EDITS = VERSIONS.filter { it >= 4 }
private val VERSIONS_WITH_TAGS = VERSIONS.filter { it >= 6 }

private inline fun List<Int>.each(check: (version: Int) -> Unit) = assertSoftly { forEach { withClue("version $it") { check(it) } } }
private inline fun everyVersion(check: (version: Int) -> Unit) = VERSIONS.each(check)
private inline fun versionsWithEdits(check: (version: Int) -> Unit) = VERSIONS_WITH_EDITS.each(check)
private inline fun versionsWithTags(check: (version: Int) -> Unit) = VERSIONS_WITH_TAGS.each(check)

/** What means something in YAML, and what a keyboard or a pasted text brings along. */
private val TYPED = listOf(
  "- item", "key: value", "# note", "'", "\"", "\\n", "&a", "*a", "!!str", "%TAG", "@", "`", "| >", "{a", "[a", "null", "~", "yes", "1", "---", "...",
  " a ", "a\n", "\na", "\n\n  a\n b\n\n", "a\n\n\n", "a\n---\nb", "a\n...\nb", "a \n b ", "a\tb", "\ta\nb", "a\n\tb", "a\r\nb", "a\rb", "a\r\n\r\n",
  "a\u0085b", "a\u2028b\u2029", "\uFEFFa", "a\u200Bb\u00A0", "\uD83D\uDE4F", "a\uD83D", "a\u0000b", "a\u0007\nb", "a\u001B", "a\u007F", "a\uFFFE",
)

private val KINDS = listOf("songs", "favorites", "tags", "history")

/** Two songs of two books, each with a record of every kind; and the same records of a third one, [bad]. */
private fun everyKind(version: Int, bad: String? = null, damagedTable: String? = null): OldDatabase {
  val numbers = listOfNotNull("PV3300#1", bad, "PV800#3")
  val hasTags = version in VERSIONS_WITH_TAGS
  return OldDatabase(
    version,
    songs = numbers.map { OldSong(listOf(it), isEdited = true, tonalities = "c major") },
    favorites = numbers,
    history = numbers.map { it to "2025-02-25 18:03:02" },
    tags = if (hasTags) listOf(OldTag("custom-00001", "Мои любимые", songs = numbers)) else emptyList(),
    damagedTable = damagedTable,
  )
}

/** The same database, whose cursors go through [change]. */
private fun MigrationDbSource.withCursor(change: (Cursor) -> Cursor): MigrationDbSource = object : MigrationDbSource by this {
  override fun query(
    distinct: Boolean,
    table: String,
    columns: Array<String>,
    selection: String?,
    selectionArgs: Array<String>?,
    groupBy: String?,
    having: String?,
    orderBy: String?,
    limit: String?,
  ): Cursor = change(this@withCursor.query(distinct, table, columns, selection, selectionArgs, groupBy, having, orderBy, limit))
}

private fun Cursor.throwingAtRow(error: Exception): Cursor = object : Cursor by this {
  override fun getColumnIndexOrThrow(columnName: String?): Int = throw error
}

private fun Backup.numbersByKind(): Map<String, Set<SongNumber>> = mapOf(
  "songs" to songs.orEmpty().map { it.number }.toSet(),
  "favorites" to favorites.orEmpty().toSet(),
  "tags" to tags.orEmpty().flatMap { it.songs }.toSet(),
  "history" to history.orEmpty().map { it.songNumber }.toSet(),
)

private fun number(text: String) = DomainSongNumber.parse(text).let { SongNumber(it.bookId, it.number) }

private fun MigrationDbSource.reader(): PwsDbDataProvider = listOf(PwsDb1xDataProvider(this), PwsDb2xDataProvider(this)).first { version in it.dbVersions }

/** What a restore writes into a song. The other fields of a song in a Backup mean nothing to it. */
private suspend fun OldDatabase.edits(): Map<String, SongUserEdit> = userData().backup.songs.orEmpty().associate {
  "${it.number.bookId}#${it.number.number}" to
    SongUserEdit(it.name, it.lyric, it.tonalities.orEmpty(), it.author, it.translator, it.composer, it.bibleRef, it.year)
}

/** A tag without its id: that of the user's tag means nothing to a restore. */
private data class TagRecord(val name: String, val color: Color, val priority: Int, val isPredefined: Boolean, val songs: Set<SongNumber>)

private suspend fun OldDatabase.tags() = userData().backup.tags.orEmpty().map { TagRecord(it.name, it.color, it.priority, it.predefined, it.songs) }

/** [backup] is what could be read, [skipped] how many records of a kind could not; [failure] is not null when a whole kind could not. */
private class UserData(val backup: Backup, val skipped: Map<LegacyKind, Int>, val failure: Throwable?)

private suspend fun MigrationDbSource.userData(): UserData = reader().getUserData().let { data ->
  UserData(data.backup, data.skipped.mapValues { it.value.count }, data.failure)
}
