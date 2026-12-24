package io.github.alelk.pws.database.support

import android.database.Cursor
import androidx.core.database.getStringOrNull
import io.github.alelk.pws.database.catchingFailure
import io.github.alelk.pws.domain.core.BibleRef
import io.github.alelk.pws.domain.core.SongNumber
import io.github.alelk.pws.domain.core.Year
import io.github.alelk.pws.domain.person.Person
import io.github.alelk.pws.domain.tonality.Tonality

/** An edited song with every field of it: a restore writes them all, so what is missing here becomes empty there. */
data class SongChange(
  val number: SongNumber,
  val name: String,
  val lyric: String,
  val tonalities: List<Tonality>? = null,
  val author: Person? = null,
  val translator: Person? = null,
  val composer: Person? = null,
  val bibleRef: BibleRef? = null,
  val year: Year? = null,
) {
  init {
    require(lyric.isNotBlank()) { "song $number lyric should not be blank" }
  }
}

/** The columns that [songChange] reads; [song] is the alias of the table of songs, [lyric] its column with the text. */
internal fun songChangeColumns(song: String, lyric: String): Array<String> = arrayOf("$song.$lyric as lyric") + SONG_FIELDS.map { "$song.$it as $it" }

/** The edit in this row. An empty field is no value; an unknown tonality or year is left out, the rest of the edit stays. */
internal fun Cursor.songChange(number: SongNumber): SongChange {
  fun text(column: String): String? = getStringOrNull(getColumnIndexOrThrow(column))?.takeIf { it.isNotBlank() }
  fun person(column: String): Person? = text(column)?.let(::Person)
  return SongChange(
    number = number,
    name = text("name") ?: "?",
    lyric = text("lyric").orEmpty(),
    tonalities = text("tonalities")?.split(';')?.mapNotNull { catchingFailure { Tonality.fromIdentifier(it.trim()) }.getOrNull() },
    author = person("author"),
    translator = person("translator"),
    composer = person("composer"),
    bibleRef = text("bibleref")?.let(::BibleRef),
    year = text("year")?.let { catchingFailure { Year.parse(it.trim()) }.getOrNull() },
  )
}

private val SONG_FIELDS = listOf("name", "author", "translator", "composer", "tonalities", "year", "bibleref")
