// commonMain — file primitives the factory needs before Room exists. commonMain may not import
// java.io (kmp-architecture purity gate); the actuals live in `jvmCommonMain`, shared by androidMain
// and jvmMain, over java.io.File (shown below the divider). A leaf module with no service
// semantics is the one place expect/actual beats an interface + Koin binding.
package io.github.myorg.myapp.data.db

/** `true` if [path] is a regular file with at least one byte (an empty file is "no database yet"). */
internal expect fun fileHasContent(path: String): Boolean

/** Byte-for-byte copy; creates parent directories of [to]. */
internal expect fun copyFile(
    from: String,
    to: String,
)

internal expect fun deleteFile(path: String)

internal expect fun fileExists(path: String): Boolean

internal expect fun parentDirectory(path: String): String

/** Immediate subdirectory names of [directory]; empty when it does not exist. */
internal expect fun subdirectories(directory: String): List<String>

internal expect fun deleteDirectory(directory: String)

internal expect fun pathIn(
    directory: String,
    name: String,
): String

// ---------------------------------------------------------------------------------------------
// jvmCommonMain/.../DatabaseFiles.jvmCommon.kt
//
// package io.github.myorg.myapp.data.db
//
// import java.io.File
//
// internal actual fun fileHasContent(path: String): Boolean = File(path).let { it.isFile && it.length() > 0 }
//
// internal actual fun copyFile(from: String, to: String) {
//     File(to).parentFile?.mkdirs()
//     File(from).copyTo(File(to), overwrite = true)
// }
//
// internal actual fun deleteFile(path: String) { File(path).delete() }
// internal actual fun fileExists(path: String): Boolean = File(path).isFile
// internal actual fun parentDirectory(path: String): String = File(path).absoluteFile.parentFile.path
// internal actual fun subdirectories(directory: String): List<String> =
//     File(directory).listFiles { f -> f.isDirectory }.orEmpty().map { it.name }
// internal actual fun deleteDirectory(directory: String) { File(directory).deleteRecursively() }
// internal actual fun pathIn(directory: String, name: String): String = File(directory, name).path
