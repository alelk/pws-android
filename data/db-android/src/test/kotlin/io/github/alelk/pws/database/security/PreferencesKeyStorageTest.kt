package io.github.alelk.pws.database.security

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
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

    fun storage(prefs: FakePreferences) = PreferencesKeyStorage(
      prefs,
      File("no such file"),
      FakeLegacyStorage(V1.None),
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
