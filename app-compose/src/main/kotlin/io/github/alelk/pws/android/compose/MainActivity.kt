package io.github.alelk.pws.android.compose

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import io.github.alelk.pws.android.compose.flavor.MONETIZATION
import io.github.alelk.pws.android.compose.flavor.flavorShowPaywall
import io.github.alelk.pws.android.compose.platform.AndroidShareActions
import io.github.alelk.pws.android.compose.platform.AndroidShellToaster
import io.github.alelk.pws.android.compose.platform.AndroidUrlActions
import io.github.alelk.pws.android.compose.platform.BackupFileActions
import io.github.alelk.pws.android.compose.platform.BundleImportActions
import io.github.alelk.pws.android.compose.platform.rememberBackupLaunchers
import io.github.alelk.pws.android.compose.platform.rememberBundleImportLauncher
import io.github.alelk.pws.android.compose.platform.rememberTelemetrySettings
import io.github.alelk.pws.android.compose.telemetry.TelemetryConsentStore
import io.github.alelk.pws.features.app.AppRoot
import io.github.alelk.pws.features.booklibrary.BookLibraryExternalActions
import io.github.alelk.pws.features.settings.SettingsExternalActions
import io.github.alelk.pws.features.song.detail.SongDetailExternalActions
import org.koin.android.ext.android.get

/** Shell wiring only: platform actions, telemetry consent and the pws-core [AppRoot], once [DatabaseStartup] is ready. */
class MainActivity : ComponentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)

    val startup = get<DatabaseStartup>()
    setContent {
      val state by startup.state.collectAsState()

      @OptIn(ExperimentalComposeUiApi::class)
      Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
        when (val current = state) {
          DatabaseState.Opening -> DatabaseOpeningScreen(remember { get() })
          DatabaseState.Ready -> Songbook()
          is DatabaseState.Failed -> DatabaseUnavailableScreen(
            observePreferences = remember { get() },
            failed = current,
            onShown = { startup.onFailureShown() },
            onTryAgain = { startup.start() },
            onStartAfresh = { startup.startAfresh(current) },
          )
          is DatabaseState.Broken -> throw current.error
        }
      }
    }
  }

  /** The user leaves the app: the safety copy of the data is brought up to date in the background. */
  override fun onStop() {
    super.onStop()
    get<SafetyCopy>().onLeave()
  }

  /**
   * The app itself. Everything that needs the database is made here, so not before it is open. The file pickers too: a result that comes
   * to a recreated activity earlier waits in its `ActivityResultRegistry` until they are registered, and by then the legacy migration
   * is over.
   */
  @Suppress("ktlint:standard:function-naming") // a composable
  @Composable
  private fun Songbook() {
    val toaster = remember { AndroidShellToaster(this) }
    val urlActions = remember { AndroidUrlActions(this, get(), toaster) }
    val shareActions = remember { AndroidShareActions(this, get(), toaster) }
    val backup = rememberBackupLaunchers(remember { BackupFileActions(this, get<BackupManager>(), get<PendingRestore>(), get(), toaster) })
    val importBundle = rememberBundleImportLauncher(remember { BundleImportActions(get(), get(), toaster) })
    val telemetryConsent = remember { get<TelemetryConsentStore>() }
    val appVersion = remember { packageManager.getPackageInfo(packageName, 0).versionName ?: "Unknown" }
    // Blocked premium gates are handled by UpsellHost in AppRoot (paywall or "Pro — coming soon");
    // the shell only supplies the paywall action below, when purchases are enabled.
    val settingsActions = remember(backup) {
      SettingsExternalActions(
        openUrl = urlActions::openUrl,
        sendEmail = urlActions::sendEmail,
        exportBackup = backup.exportBackup,
        importBackup = backup.importBackup,
        // Only a build that can sell premium right now gets a paywall; otherwise a blocked gate
        // shows "Pro — coming soon" (rustore) or never fires (free builds).
        openPaywall = if (MONETIZATION.purchasesEnabled) {
          { feature -> flavorShowPaywall(this, feature) }
        } else {
          null
        },
      )
    }

    AppRoot(
      appVersion = appVersion,
      onKeepScreenOnChanged = ::setKeepScreenOn,
      settingsExternalActions = settingsActions,
      songDetailExternalActions = remember { SongDetailExternalActions(shareText = shareActions::shareText) },
      bookLibraryExternalActions = remember(importBundle) { BookLibraryExternalActions(importBundle) },
      telemetrySettings = rememberTelemetrySettings(telemetryConsent),
    )
  }

  // Window FLAG_KEEP_SCREEN_ON is handled here, in the shell; AppRoot reports the preference.
  // iOS analog: UIApplication.shared.isIdleTimerDisabled
  private fun setKeepScreenOn(keepScreenOn: Boolean) {
    if (keepScreenOn) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }
}
