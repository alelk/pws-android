package io.github.alelk.pws.database.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import br.com.colman.kotest.FeatureSpec
import br.com.colman.kotest.android.extensions.robolectric.RobolectricTest
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.File

/**
 * [DatabaseKeys] over real `SharedPreferences` and `android.util.Base64`; the vault is the one of the JVM, Robolectric has no
 * Android Keystore. The outcome table is locked by [DatabaseKeysTest].
 */
@RobolectricTest(sdk = [34, 37])
class KeyManagerTest :
  FeatureSpec({

    /** One phone: its vault and the name of its preferences. */
    class Phone(var hasDatabase: Boolean = false) {
      private val context = ApplicationProvider.getApplicationContext<Context>()
      private val name = "test_key_manager_${System.nanoTime()}"
      val vault = FakeVault(Keystore.Works, failures = 0)
      val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
      val file = File(context.applicationInfo.dataDir, "shared_prefs/$name.xml")

      /** As the app makes it: a new one for every question. */
      fun keys() = DatabaseKeys(vault, PreferencesKeyStorage(prefs, file, FakeLegacyStorage(V1.None), copiesOf(file)), { hasDatabase })
      fun passphrase(): String = keys().passphrase().passphraseOrThrow().decodeToString()
    }

    feature("the passphrase in real preferences") {

      scenario("the first call makes 64 lowercase hex characters") {
        Phone().passphrase() shouldMatch Regex("[0-9a-f]{64}")
      }

      scenario("the second call returns the same one, also when there is a database by now") {
        val phone = Phone()
        val first = phone.passphrase()
        phone.passphrase() shouldBe first
        phone.hasDatabase = true
        phone.passphrase() shouldBe first
      }

      scenario("two phones have different ones") {
        Phone().passphrase() shouldNotBe Phone().passphrase()
      }

      scenario("it is on the disk when it is returned, encrypted") {
        val phone = Phone()
        val passphrase = phone.passphrase()
        val content = phone.file.readText()
        content.contains("db_passphrase") shouldBe true
        content.contains(passphrase) shouldBe false
      }

      scenario("the old one stays when a new one takes its place") {
        val phone = Phone()
        val first = phone.passphrase()
        val old = phone.prefs.getString("db_passphrase", null)
        phone.keys().renew().passphraseOrThrow().decodeToString() shouldNotBe first
        phone.prefs.getString("db_passphrase.old.1", null) shouldBe old
        phone.prefs.getString("db_passphrase_alias.old.1", null) shouldBe DatabaseKeys.KEYSTORE_ALIAS
      }
    }

    feature("the file of the preferences") {
      scenario("preferences without an entry are not a file that was not read") {
        val phone = Phone(hasDatabase = true)
        phone.prefs.edit().putString("a", "b").commit()
        phone.prefs.edit().remove("a").commit()
        phone.file.length() shouldNotBe 0L
        phone.keys().passphrase().shouldBeInstanceOf<DatabaseKey.Lost>()
      }
    }
  })
