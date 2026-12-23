package io.github.alelk.pws.android.compose.platform

/** Remembers the resource of every message in [toasts], and the numbers that went into them in [counts]. */
internal class RecordingToaster(private val toasts: MutableList<Int>) : ShellToaster {
  val counts = mutableListOf<Int>()

  override fun show(messageRes: Int) {
    toasts += messageRes
  }

  override fun showCount(messageRes: Int, count: Int) {
    toasts += messageRes
    counts += count
  }

  override fun showLong(messageRes: Int) {
    toasts += messageRes
  }
}
