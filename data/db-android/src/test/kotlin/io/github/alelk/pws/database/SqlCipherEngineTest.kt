package io.github.alelk.pws.database

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.maps.shouldContainExactly
import java.io.File
import java.util.zip.ZipFile

/** The SQLite of the SQLCipher that e2e flow 20 (`20-search-misspelled.yaml`) has passed with on a device or an emulator. */
private const val CHECKED_ON_DEVICE = "3.54.1"

/**
 * The SQLite inside SQLCipher is one the search was checked with on a device (plan `2026-12-24_find-and-open-song`, stage 24.7).
 *
 * Why: the tests on a JVM run on another SQLite, and SQLCipher for Android does not load there. SQLite 3.53.x (SQLCipher 4.18.0–4.19.1) takes every word
 * after the second column of the search index for a corrupt index, so the dictionary `songs_fts_words` fails on every phone — while every test was green.
 *
 * Red after an update of `sqlcipher`? Install the new build on an emulator, pass flow 20 with it, then change [CHECKED_ON_DEVICE].
 * See it red: `sqlcipher = "4.18.0"` in `libs.versions.toml`.
 */
class SqlCipherEngineTest :
  FunSpec({
    test("the SQLite of SQLCipher is the one checked on a device, for every processor") {
      val library = File(checkNotNull(System.getProperty("pws.sqlcipher.aar")) { "the path of the library comes from build.gradle.kts" })
      val engines = ZipFile(library).use { zip ->
        zip.entries().asSequence().filter { it.name.endsWith("/libsqlcipher.so") }.associate { entry ->
          entry.name.split('/')[1] to sqliteVersions(zip.getInputStream(entry).use { it.readBytes() })
        }
      }
      withClue("${library.name}: pass e2e flow 20 with this SQLite on an emulator before changing CHECKED_ON_DEVICE") {
        engines shouldContainExactly
          listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64").associateWith { setOf(CHECKED_ON_DEVICE) }
      }
    }
  })

/** `sqlite_version()` as it lies in the machine code: a string of its own, ended by a zero byte. */
private fun sqliteVersions(code: ByteArray): Set<String> =
  Regex("""(?<![\d.])(3\.\d{2}\.\d{1,2})\u0000""").findAll(code.toString(Charsets.ISO_8859_1)).map { it.groupValues[1] }.toSet()
