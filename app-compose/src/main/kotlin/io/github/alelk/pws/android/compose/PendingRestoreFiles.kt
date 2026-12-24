package io.github.alelk.pws.android.compose

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The files of [PendingRestore] (the table is in its KDoc): their names and the moves between them. The rule of them all: a copy
 * is never deleted or overwritten while it is the only one. The callers see to it that one operation runs at a time.
 *
 * @param dir the app's `filesDir`
 * @param write puts bytes into a file, replacing it; must be atomic
 */
internal class PendingRestoreFiles(private val dir: File, private val write: (File, ByteArray) -> Unit) {
  val pending = File(dir, PendingRestore.FILE_NAME)
  val original = File(dir, "pending_user_restore.original.yaml")
  val nextOriginal = File(dir, "pending_user_restore.original-next.yaml")
  val nextRest = File(dir, "pending_user_restore.rest-next.yaml")

  fun write(file: File, bytes: ByteArray) = write.invoke(file, bytes)

  /** The staged copy is there and `pending` is not it any more: only the last rename of the adoption is missing. */
  val isAdoptionCutOff: Boolean
    get() = nextOriginal.exists() && (!pending.exists() || !pending.readBytes().contentEquals(nextOriginal.readBytes()))

  /** The copies that no version has read so far. */
  private val unreadable: List<File> get() = dir.listFiles().orEmpty().filter { UNREADABLE.matches(it.name) }

  val hasUnreadable: Boolean get() = unreadable.isNotEmpty()

  /** The `versionCode` in the name of an unreadable copy, and which one of that version it is. */
  private val File.unreadableBy: Pair<Int, Int>
    get() = UNREADABLE.matchEntire(name)?.destructured.let { (it?.component1()?.toIntOrNull() ?: 0) to (it?.component2()?.toIntOrNull() ?: 1) }

  /**
   * A newer whole copy takes the place of every earlier one. Next to an unreadable copy a pending file may also be what an import has
   * left to wait, so there the newer copy is staged as `original-next` first: that is how [settleAccept] tells them apart.
   */
  fun accept(bytes: ByteArray) {
    keepAside(pending, unlessIt = bytes)
    if (original.exists() && hasUnreadable) {
      keepAside(nextOriginal, unlessIt = bytes)
      write(nextOriginal, bytes)
    }
    write(pending, bytes)
    finishAccept(bytes)
  }

  private fun finishAccept(bytes: ByteArray) {
    unreadable.forEach { supersede(it) }
    keepAside(original, unlessIt = bytes)
    write(original, bytes)
    if (nextOriginal.exists()) supersede(nextOriginal)
  }

  /** Finishes an [accept] that was cut off, so that an older unreadable copy does not come back over the newer one. */
  fun settleAccept() {
    when {
      // Whoever else writes the pending file writes `original` before it.
      !original.exists() -> if (pending.exists()) unreadable.forEach { supersede(it) }

      nextOriginal.exists() -> {
        val arrived = nextOriginal.readBytes()
        if (pending.exists() && pending.readBytes().contentEquals(arrived)) finishAccept(arrived) else supersede(nextOriginal)
      }
    }
  }

  /** [file] could not be read by the version [versionCode]. */
  fun putAsideUnreadable(file: File, versionCode: Int) {
    val names = sequenceOf("$versionCode") + generateSequence(2) { it + 1 }.map { "$versionCode-$it" }
    move(file, names.map { File(dir, "pending_user_restore.unreadable-$it.yaml") }.first { !it.exists() })
  }

  /** The newest copy that another version could not read gets its name back, and `original`: it has never been applied. */
  fun bringBackUnreadable(versionCode: Int) {
    val newest = unreadableByOthers(versionCode).firstOrNull() ?: return
    if (!original.exists()) write(original, newest.readBytes())
    move(newest, pending)
  }

  fun supersede(file: File) = move(file, supersededName())

  /** [file] is about to be replaced. Copied, not renamed: a kill before the replacement leaves it where it was. */
  fun keepAside(file: File, unlessIt: ByteArray) {
    if (!file.exists()) return
    val content = catchingFailure { file.readBytes() }.getOrNull()
    when {
      content == null -> supersede(file) // cannot be copied, and must not stand in the way of the new copy
      !content.contentEquals(unlessIt) -> write(supersededName(), content)
    }
  }

  /**
   * `pending` is about to give way to what could be read of it, so its whole text must be in another file. As a rule that is
   * `original`; not after an [PendingRestore.accept] that was cut off before it wrote its `original` over an older one.
   */
  fun keepWholePending(bytes: ByteArray) {
    val others = dir.listFiles().orEmpty().filter { it.isFile && it.name.startsWith(PREFIX) && it.name.endsWith(".yaml") && it != pending }
    if (others.none { it.length() == bytes.size.toLong() && it.readBytes().contentEquals(bytes) }) write(supersededName(), bytes)
  }

  /**
   * The only place that deletes a copy: nothing of it is left to apply, and the whole text is in `original`, staged for it, or
   * - where records of it could not be read - put aside by [keepWholePending].
   */
  fun deletePending() {
    if (!pending.delete()) throw IOException("${pending.name} cannot be deleted")
  }

  /** The copies that this version has not tried to read yet, the newest first. */
  fun unreadableByOthers(versionCode: Int): List<File> = unreadable
    .filter { it.unreadableBy.first != versionCode }
    .sortedWith(compareByDescending<File> { it.unreadableBy.first }.thenByDescending { it.unreadableBy.second })

  private fun supersededName(): File = generateSequence(1) { it + 1 }
    .map { File(dir, "pending_user_restore.superseded-$it.yaml") }
    .first { !it.exists() }

  private companion object {
    const val PREFIX = "pending_user_restore."
    val UNREADABLE = Regex("""pending_user_restore\.unreadable-(\d+)(?:-(\d+))?\.yaml""")
  }
}

/**
 * Replaces [file] with [bytes] so that a kill or a power cut at any moment leaves either the old content or the new
 * one: a temporary file next to it, forced to the disk, then a rename.
 */
internal fun writeDurably(file: File, bytes: ByteArray) {
  val temporary = File(file.parentFile, "${file.name}.tmp")
  try {
    FileOutputStream(temporary).use {
      it.write(bytes)
      it.fd.sync()
    }
    if (!temporary.renameTo(file)) throw IOException("${temporary.name} cannot be renamed to ${file.name}")
  } finally {
    temporary.delete() // only after a failure is there anything to delete
  }
}

/** `renameTo` replaces an existing file silently; here nothing may be replaced. */
internal fun move(from: File, to: File) {
  if (to.exists()) throw IOException("${to.name} already exists")
  rename(from, to)
}

/** Takes the place of [to] if it exists. */
internal fun rename(from: File, to: File) {
  if (!from.renameTo(to)) throw IOException("${from.name} cannot be renamed to ${to.name}")
}
