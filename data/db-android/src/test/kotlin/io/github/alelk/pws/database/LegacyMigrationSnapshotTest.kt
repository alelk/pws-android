package io.github.alelk.pws.database

import br.com.colman.kotest.FeatureSpec
import br.com.colman.kotest.android.extensions.robolectric.RobolectricTest
import io.github.alelk.pws.database.song.SongEntity
import io.github.alelk.pws.database.tag.TagEntity
import io.github.alelk.pws.domain.core.BibleRef
import io.github.alelk.pws.domain.core.Color
import io.github.alelk.pws.domain.core.Locale
import io.github.alelk.pws.domain.core.Version
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.core.ids.SongId
import io.github.alelk.pws.domain.core.ids.TagId
import io.github.alelk.pws.domain.person.Person
import io.github.alelk.pws.domain.tonality.Tonality
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * What the migration of every sample database leaves in an empty database of this version: how many records of each kind, and one
 * of each kind whole (plan 2026-12-23, step 21). A kind that gets lost on the way shows here.
 *
 * Steps 21.2 and 21.3 change how the data gets there: they may change [migrate], and not a number or a record below.
 */
@RobolectricTest(sdk = [34, 37])
class LegacyMigrationSnapshotTest :
  FeatureSpec({

    beforeContainer { setupTimberForTest() }

    SAMPLES.forEach { sample ->
      feature("a database of ${sample.file}") {
        val db = pwsDbForTest(inMemory = true, "pws-db")
        withSqliteDb(File("src/test/resources/test-db/${sample.file}")) { it.migrate(db) }

        scenario("books: with their songs and priorities; a book without songs does not come") {
          db.bookStatisticDao().getAll().associate { it.id.identifier to it.priority } shouldContainExactly sample.books
          db.songDao().count() shouldBe sample.songs
          db.songNumberDao().count() shouldBe sample.songNumbers
        }

        scenario("favorites: all of them, in the order of the user") {
          db.favoriteDao().getAllFlow().first().map { it.position to db.numberOf(it.bookId, it.songId) } shouldContainExactly
            sample.favorites.mapIndexed { index, number -> index + 1 to number }
        }

        scenario("history: every view with its time") {
          val views = db.historyDao().getAllFlow().first().map { "${db.numberOf(it.bookId, it.songId)} at ${it.accessTimestamp}" }
          views shouldHaveSize sample.views
          views shouldContain sample.view
        }

        scenario("edited songs: all of them, and every field but the year") {
          val edited = db.songDao().getAllEdited()
          edited.map { it.song.id.value }.toSet() shouldBe sample.editedSongs
          edited shouldHaveSize sample.editedSongNumbers
          val song = edited.first { it.song.id == sample.edit.id }.song
          song.copy(lyric = "", year = null, tonalities = song.tonalities.orEmpty()) shouldBe sample.edit
          song.lyric.length shouldBe sample.lyricLength
          song.lyric shouldContain sample.lyricPart
        }

        scenario("the user's tags: at the end of the list, with their songs") {
          val tags = db.tagDao().getAllNotPredefined()
          // Which of two tags gets which id is up to the order of rows in the old database.
          tags.map { it.id.identifier }.toSet() shouldBe List(sample.customTags.size) { "custom-0000${it + 1}" }.toSet()
          tags.map { it.withSongs(db) }.toSet() shouldBe sample.customTags
        }

        scenario("built-in tags: created with their old ids, with their songs") {
          val (custom, builtIn) = db.tagDao().getAll(limit = 1000, offset = 0).partition { !it.predefined }
          builtIn shouldHaveSize sample.builtInTags
          builtIn shouldContain sample.builtInTag
          sample.builtInTag.withSongs(db).songs shouldBe sample.songsOfBuiltInTag
          db.songTagDao().count() shouldBe sample.songsOfBuiltInTags + custom.sumOf { it.withSongs(db).songs.size }
        }

        // Not a wish: `getBooks` does not read the year. The user could change it in 3.x, and here it is lost.
        if (sample.hasLostYear) {
          scenario("the year of an edited song does not come") {
            db.songDao().getById(sample.edit.id)!!.year.shouldBeNull()
          }
        }
      }
    }
  })

/** The seam: the whole way of the data of an old database into [db]. */
private suspend fun MigrationDbSource.migrate(db: PwsDatabase) {
  migrateDataTo(db).getOrThrow()
}

private suspend fun PwsDatabase.numberOf(bookId: BookId, songId: SongId) = "$bookId#${songNumberDao().getById(bookId, songId)!!.number}"

private data class TagWithSongs(val name: String, val color: Color, val priority: Int, val songs: Set<Long>)

private suspend fun TagEntity.withSongs(db: PwsDatabase) =
  TagWithSongs(name, color, priority, db.songTagDao().getAll(limit = 1000, offset = 0).filter { it.tagId == id }.map { it.songId.value }.toSet())

private fun customTag(name: String, color: String, vararg songs: Long) = TagWithSongs(name, Color.parse(color), priority = 1000, songs.toSet())

private fun builtInTag(id: String, name: String, color: String) =
  TagEntity(id = TagId.parse(id), name = name, priority = 0, color = Color.parse(color), predefined = true)

@Suppress("LongParameterList") // one parameter per field of the record
private fun edit(
  id: Long,
  name: String,
  author: String? = null,
  translator: String? = null,
  composer: String? = null,
  tonalities: List<Tonality>,
  bibleRef: String? = null,
) = SongEntity(
  id = SongId(id),
  version = Version(0, 0),
  locale = Locale.RU,
  name = name,
  lyric = "",
  author = author?.let(::Person),
  translator = translator?.let(::Person),
  composer = composer?.let(::Person),
  tonalities = tonalities,
  bibleRef = bibleRef?.let(::BibleRef),
  edited = true,
)

@Suppress("LongParameterList") // one parameter per expectation
private class Sample(
  val file: String,
  /** The books that come, with their priorities. */
  val books: Map<String, Int>,
  val songs: Int,
  val songNumbers: Int,
  /** In the order of the list. */
  val favorites: List<String>,
  val views: Int,
  val view: String,
  val editedSongs: Set<Long>,
  /** A song edited once is listed under each of its numbers. */
  val editedSongNumbers: Int,
  /** One of [editedSongs], whole but for the lyric: its length and the part the user has written are below. */
  val edit: SongEntity,
  val lyricLength: Int,
  val lyricPart: String,
  val customTags: Set<TagWithSongs>,
  val builtInTags: Int,
  /** One of the built-in tags, whole. */
  val builtInTag: TagEntity,
  val songsOfBuiltInTag: Set<Long>,
  /** Links of all the built-in tags together. */
  val songsOfBuiltInTags: Int,
  val hasLostYear: Boolean = false,
)

private val BOOKS_OF_2X = mapOf(
  "PV3300" to 40,
  "PV3055" to 35,
  "PV2555" to 30,
  "PV2001" to 25,
  "PV800" to 20,
  "YunostIisusu" to 15,
  "DerjisHrista" to 14,
  "PesnHvaly" to 13,
  "TPMS" to 12,
)

private val SAMPLES = listOf(
  Sample(
    file = "v6-with-user-data/pws.1.8.0.dbz",
    books = BOOKS_OF_2X.mapValues { 1 },
    songs = 135,
    songNumbers = 290,
    favorites = listOf("PV3300#1", "PV3300#3", "PV3300#5", "PV3300#7", "PV3300#9"),
    views = 14,
    view = "PV3300#22 at 2025-02-25T18:13:40",
    editedSongs = setOf(11, 12, 11010, 11015, 11018),
    editedSongNumbers = 17,
    edit = edit(
      id = 11015,
      name = "Господь! Пребудь Ты с нами",
      author = "Н. М. Четвернина 1890 г.",
      composer = "E. Gebhardt",
      tonalities = listOf(Tonality.C_MINOR),
    ),
    lyricLength = 419,
    lyricPart = "This song is edited (empty bible reference + tonality)",
    customTags = setOf(customTag("Custom-Category", "#6dc950", 11019, 11020, 11021)),
    builtInTags = 30,
    builtInTag = builtInTag("god-love-and-greatness", "Божья Любовь и Величие", "#000000"),
    songsOfBuiltInTag = setOf(11021),
    songsOfBuiltInTags = 77,
  ),
  Sample(
    file = "v11-with-user-data/pws.2.0.0.dbz",
    books = BOOKS_OF_2X,
    songs = 135,
    songNumbers = 290,
    favorites = listOf("PV800#1", "YunostIisusu#1", "YunostIisusu#2", "PesnHvaly#1"),
    views = 10,
    view = "PV2001#4 at 2025-10-29T19:41:43.204058",
    editedSongs = setOf(11000, 11001, 11002, 16000, 20001),
    editedSongNumbers = 15,
    edit = edit(
      id = 11000,
      name = "Слушайте повесть любви в простоте",
      author = "Роберт Ловри",
      translator = "И. С. Проханов",
      composer = "E. Gebhardt",
      tonalities = listOf(Tonality.B_MAJOR),
      bibleRef = "Bible Ref - Edited!",
    ),
    lyricLength = 650,
    lyricPart = "!!!Edited Song - 1!!!",
    customTags = setOf(
      customTag("Custom - 1-1", "#942729", 11001, 20001),
      customTag("Custom - 2", "#c55097", 11002, 20000, 20001, 20002, 20004),
    ),
    builtInTags = 30,
    builtInTag = builtInTag("before-gathering", "Перед Началом Собрания", "#0200ac"),
    songsOfBuiltInTag = setOf(11000, 20000),
    songsOfBuiltInTags = 15,
  ),
  Sample(
    file = "v12-with-user-data/pws.3.0.0.dbz",
    books = BOOKS_OF_2X,
    songs = 135,
    songNumbers = 290,
    favorites = listOf("PV3300#10", "PV3300#12", "DerjisHrista#9", "PV2001#5"),
    views = 9,
    view = "TPMS#7 at 2026-06-18T16:56:44.132057",
    editedSongs = setOf(11034, 11036),
    editedSongNumbers = 7,
    edit = edit(
      id = 11036,
      name = "Test Title",
      author = "Test Author",
      translator = "Test Translator",
      composer = "Test Composer",
      tonalities = listOf(Tonality.A_MAJOR, Tonality.B_FLAT_MAJOR, Tonality.B_FLAT_MINOR),
      bibleRef = "test bible ref",
    ),
    lyricLength = 796,
    lyricPart = "Edit 2!!!!",
    customTags = setOf(customTag("New Tag 1", "#ba68c8", 11003), customTag("New Tag 2", "#e57373", 11003, 11004)),
    builtInTags = 34,
    builtInTag = builtInTag("harvest", "Жатвенные", "#d3d3d3"),
    songsOfBuiltInTag = setOf(11036),
    songsOfBuiltInTags = 56,
    hasLostYear = true,
  ),
  Sample(
    file = "v13-with-user-data/pws-ru-test-3.2.3.dbz",
    books = BOOKS_OF_2X + mapOf("we-will-sing-and-praise" to 19, "psalms-of-zion-3" to 18),
    songs = 157,
    songNumbers = 220,
    favorites = listOf("PV2555#10", "PV2555#12", "PV2555#14", "we-will-sing-and-praise#5"),
    views = 8,
    view = "psalms-of-zion-3#12 at 2026-06-18T15:25:47.000887",
    editedSongs = setOf(11018),
    editedSongNumbers = 5,
    edit = edit(
      id = 11018,
      name = "Edited Title - 100",
      author = "Test Author",
      translator = "Edited Translator",
      composer = "Edited Composer",
      tonalities = listOf(Tonality.F_MAJOR, Tonality.D_MAJOR),
      bibleRef = "bible text",
    ),
    lyricLength = 450,
    lyricPart = "Edited song Text!!!",
    customTags = setOf(customTag("Test Tag", "#7986cb", 11012, 31005), customTag("Test Tag 2", "#ba68c8", 31005)),
    builtInTags = 34,
    builtInTag = builtInTag("about-the-word-of-god", "О Слове Божьем", "#d3d3d3"),
    songsOfBuiltInTag = setOf(11018),
    songsOfBuiltInTags = 74,
    hasLostYear = true,
  ),
  Sample(
    file = "v11-rustore-2.3.1/pws.2.3.0.dbz",
    books = mapOf("PV3300" to 40, "PV800" to 20, "YunostIisusu" to 15),
    songs = 109,
    songNumbers = 120,
    favorites = listOf("PV3300#1", "PV3300#5", "PV800#3", "YunostIisusu#2"),
    views = 5,
    view = "PV800#3 at 2025-10-30T09:05:00.500",
    editedSongs = setOf(145, 11001),
    editedSongNumbers = 3,
    edit = edit(
      id = 11001,
      name = "Вот настал молитвы час",
      author = "И. Тэнней",
      translator = "И. С. Проханов",
      tonalities = listOf(Tonality.C_MAJOR),
    ),
    lyricLength = 705,
    lyricPart = "[fixture: edited by user]",
    customTags = setOf(customTag("Мои любимые", "#942729", 145, 11001, 11004)),
    builtInTags = 30,
    builtInTag = builtInTag("youth", "Молодёжные", "#d3d3d3"),
    songsOfBuiltInTag = setOf(11772),
    songsOfBuiltInTags = 46,
  ),
)
