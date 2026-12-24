package io.github.alelk.pws.android.compose.telemetry

/** How many causes of an error are kept; also what stops a cycle of causes. */
private const val MAX_CAUSES = 8

/** The result code of SQLite in the two shapes it comes in: `… (code 787 SQLITE_…` and `Error code: 787, …`. */
private val SQLITE_CODE = Regex("""(?:^Error code: |\(code )(\d{1,4})( SQLITE_[A-Z_]+)?""")

/**
 * The error as it may leave the phone (plan 2026-12-23, DS11): the message of any library may quote the user's data —
 * kaml quotes the text of a song. The message is replaced by the class name; the stack and up to [MAX_CAUSES] causes
 * stay, suppressed errors are dropped. From a message of SQLite only the result code is kept.
 */
internal fun Throwable.withoutMessages(): Throwable = withoutMessages(causesLeft = MAX_CAUSES)

/** What is reported instead of the original: its message is the class name of the original. */
internal class MessagelessThrowable(message: String, cause: Throwable?) : RuntimeException(message, cause)

private fun Throwable.withoutMessages(causesLeft: Int): Throwable = MessagelessThrowable(
  message = listOfNotNull(javaClass.name, sqliteCode()).joinToString(": "),
  cause = cause?.takeIf { causesLeft > 0 }?.withoutMessages(causesLeft - 1),
).also { it.stackTrace = stackTrace }

private fun Throwable.sqliteCode(): String? {
  val isSql = generateSequence<Class<*>>(javaClass) { it.superclass }.any { "SQL" in it.simpleName }
  // The last one: the text of SQLite that precedes the code may quote a query.
  val match = message?.takeIf { isSql }?.let { SQLITE_CODE.findAll(it).lastOrNull() }
  return match?.let { "code ${it.groupValues[1]}${it.groupValues[2]}" }
}
