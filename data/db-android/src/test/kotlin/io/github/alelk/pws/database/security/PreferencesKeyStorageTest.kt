package io.github.alelk.pws.database.security

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.engine.spec.tempfile
import io.kotest.matchers.shouldBe
import java.io.File
import java.util.Base64

private const val KEY_KEYSET = "__androidx_security_crypto_encrypted_prefs_key_keyset__"
private const val VALUE_KEYSET = "__androidx_security_crypto_encrypted_prefs_value_keyset__"

/**
 * What is read and written in the two files of the passphrase. The rules over them are in [DatabaseKeysTest], which runs over
 * the same storage; with real `SharedPreferences` — in [KeyManagerTest].
 */
class PreferencesKeyStorageTest :
  FunSpec({
    fun preferences(vararg entries: Pair<String, String>) = FakePreferences().apply {
      onDisk.putAll(entries)
      restart()
    }

    fun storage(prefs: FakePreferences, file: File = File("no such file")) = PreferencesKeyStorage(
      prefs,
      file,
      FakeLegacyStorage(V1.None),
      copiesOf(file),
      encode = { Base64.getEncoder().encodeToString(it) },
      decode = { Base64.getDecoder().decode(it) },
    )

    context("the present file") {
      test("a value of released versions has no alias next to it: it is the released one") {
        val storage = storage(preferences("db_passphrase" to "AQID"))
        storage.read()!!.alias shouldBe "pws_db_master_key"
        storage.read()!!.encrypted shouldBe byteArrayOf(1, 2, 3)
        storage.aliases() shouldBe setOf("pws_db_master_key")
      }

      test("an alias next to the value is the one that counts") {
        val storage = storage(preferences("db_passphrase" to "AQID", "db_passphrase_alias" to "other"))
        storage.read()!!.alias shouldBe "other"
        storage.aliases() shouldBe setOf("other")
      }

      test("a replaced value and its alias stay, and the alias is still taken") {
        val prefs = preferences("db_passphrase" to "AQID")
        storage(prefs).replace(EncryptedPassphrase("new", byteArrayOf(4))) shouldBe true
        prefs.onDisk shouldBe mapOf(
          "db_passphrase" to "BA==",
          "db_passphrase_alias" to "new",
          "db_passphrase.old.1" to "AQID",
          "db_passphrase_alias.old.1" to "pws_db_master_key",
        )
        storage(prefs).aliases() shouldBe setOf("new", "pws_db_master_key")
      }

      test("not on the disk: false, and the memory of the process is as before") {
        listOf(emptyArray(), arrayOf("db_passphrase" to "AQID"), arrayOf("db_passphrase" to "AQID", "db_passphrase_alias" to "other")).forEach {
          val prefs = preferences(*it).apply { canWrite = false }
          storage(prefs).replace(EncryptedPassphrase("new", byteArrayOf(4))) shouldBe false
          prefs.all shouldBe it.toMap()
        }
      }
    }

    context("the copy of the present file") {
      val new = EncryptedPassphrase("new", byteArrayOf(4))
      fun copies(file: File) = copiesOf(file).listFiles().orEmpty().associate { it.name to it.readText() }
      fun file(text: String) = File(tempdir(), "keys.xml").apply { writeText(text) }

      test("is made before a passphrase is stored, whether the file was read or not; one of each content") {
        listOf(preferences(), preferences("db_passphrase" to "AQID")).forEach { prefs ->
          val file = file("first")
          repeat(2) { storage(prefs, file).replace(new) shouldBe true }
          copies(file) shouldBe mapOf("keys.1.xml" to "first")
          file.writeText("second")
          storage(prefs, file).replace(new) shouldBe true
          copies(file) shouldBe mapOf("keys.1.xml" to "first", "keys.2.xml" to "second")
        }
      }

      test("is there when the passphrase does not get to the disk") {
        val file = file("first")
        storage(preferences().apply { canWrite = false }, file).replace(new) shouldBe false
        copies(file) shouldBe mapOf("keys.1.xml" to "first")
      }

      test("cannot be made: nothing is stored") {
        val file = file("first")
        copiesOf(file).writeText("a file in the place of the directory")
        val prefs = preferences("db_passphrase" to "AQID")
        runCatching { storage(prefs, file).replace(new) }.getOrDefault(false) shouldBe false
        prefs.onDisk shouldBe mapOf("db_passphrase" to "AQID")
      }

      test("a file with nothing in it is not copied") {
        listOf("", "<map />\n").forEach { text ->
          val file = file(text)
          storage(preferences(), file).replace(new) shouldBe true
          copies(file) shouldBe emptyMap()
        }
      }

      test("the aliases of a file that was not read are taken, and stay so when only its copy is left") {
        val file = file("""<string name="db_passphrase_alias">pws_db_master_key.3</string> cut sho""")
        val taken = setOf("pws_db_master_key", "pws_db_master_key.3")
        storage(preferences(), file).aliases() shouldBe taken
        storage(preferences(), file).replace(new)
        file.writeText("<map />")
        storage(preferences(), file).aliases() shouldBe taken
      }
    }

    context("the file of older versions") {
      var decryptions = 0
      fun legacy(prefs: FakePreferences, file: File = File("no such file")) = PreferencesLegacyKeyStorage(prefs, file) {
        decryptions++
        "passphrase"
      }
      val keysets = arrayOf(KEY_KEYSET to "1", VALUE_KEYSET to "2")

      test("the two keysets alone are not a passphrase: 3.8.1 makes them on every new installation") {
        legacy(preferences(*keysets)).hasLegacy() shouldBe false
        legacy(preferences()).hasLegacy() shouldBe false
      }

      test("an entry under any name is: the names are encrypted") {
        val storage = legacy(preferences(*keysets, "AaBbCc" to "3"))
        storage.hasLegacy() shouldBe true
        storage.readLegacy() shouldBe "passphrase"
      }

      test("a file that was not read may hold one") {
        legacy(preferences(), tempfile().apply { writeBytes(ByteArray(64)) }).hasLegacy() shouldBe true
      }

      test("without a keyset the library is not called: it would make new keys over the old ones") {
        decryptions = 0
        listOf(arrayOf("AaBbCc" to "3"), arrayOf(keysets[0], "AaBbCc" to "3"), arrayOf(keysets[1], "AaBbCc" to "3")).forEach {
          shouldThrow<IllegalStateException> { legacy(preferences(*it)).readLegacy() }
        }
        decryptions shouldBe 0
      }
    }
  })
