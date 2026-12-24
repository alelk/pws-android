package io.github.alelk.pws.database.support

import io.github.alelk.pws.database.catchingFailure
import io.github.alelk.pws.domain.core.Color
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.core.ids.TagId

data class Tag(val id: TagId, val name: String, val color: Color, val predefined: Boolean, val songNumbers: Map<BookId, Set<Int>> = emptyMap()) {
  init {
    require(name.isNotBlank()) { "tag $id name should not be blank" }
    songNumbers.forEach { (bookId, numbers) ->
      numbers.forEach { require(it > 0) { "invalid song number $it for book $bookId" } }
    }
  }
}

/** One tag out of its rows, each of which has one song. Rows that disagree about the tag itself are told to [onUnreadable]. */
internal fun List<Tag>.mergedById(onUnreadable: (Throwable) -> Unit): List<Tag> = groupBy { it.id }.mapNotNull { (id, rows) ->
  catchingFailure {
    val tag = rows.first()
    check(rows.all { it.copy(songNumbers = emptyMap()) == tag.copy(songNumbers = emptyMap()) }) { "the rows of the tag $id disagree about it" }
    val songNumbers = rows
      .flatMap { it.songNumbers.toList() }
      .groupBy({ (bookId, _) -> bookId }, { (_, numbers) -> numbers })
      .mapValues { (_, numbers) -> numbers.flatten().toSet() }
    tag.copy(songNumbers = songNumbers)
  }.onFailure { error -> rows.forEach { _ -> onUnreadable(error) } }.getOrNull()
}
