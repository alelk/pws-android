package io.github.alelk.pws.android.compose

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.preferences.core.edit
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.File

/**
 * A damaged `app-settings` file must not keep the app from starting (S1, plan 2026-12-23, step 17.4).
 *
 * The store is the app's own ([appSettingsDataStore]); it is a plain file, so no Android runtime is needed. The
 * delegate is one per process and keeps the folder of its first caller: no other test without Robolectric may open it.
 */
class AppSettingsCorruptionTest :
  FunSpec({

    afterTest { stopKoin() }

    test("a damaged app-settings file reads as empty settings, is reported, and can be written again") {
      val dir = tempdir()
      // What a power cut leaves: the file has its length, but holds zeros.
      File(dir, "datastore/app-settings.preferences_pb").apply { parentFile!!.mkdirs() }.writeBytes(ByteArray(64))
      val errors = mutableListOf<String?>()
      startKoin {
        modules(
          module {
            single<Telemetry> {
              object : Telemetry by NoOpTelemetry {
                override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
                  errors += message
                }
              }
            }
          },
        )
      }
      val context: Context = object : ContextWrapper(null) {
        override fun getFilesDir(): File = dir
        override fun getApplicationContext(): Context = this
      }
      val store = context.appSettingsDataStore()

      store.data.first().asMap().shouldBeEmpty()
      errors shouldContainExactly listOf("app_settings_corrupted")

      store.edit { it[appThemeKey] = "dark" }
      store.data.first()[appThemeKey] shouldBe "dark"
    }
  })
