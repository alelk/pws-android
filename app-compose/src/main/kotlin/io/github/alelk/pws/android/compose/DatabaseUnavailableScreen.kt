@file:Suppress("ktlint:standard:function-naming") // composables

package io.github.alelk.pws.android.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.alelk.pws.domain.preferences.usecase.ObserveAppPreferencesUseCase
import io.github.alelk.pws.features.app.AppThemeFromPreferences

/** What is shown while the database is being opened: an empty screen in the user's theme, like the one of `AppRoot` before its gate. */
@Composable
internal fun DatabaseOpeningScreen(observePreferences: ObserveAppPreferencesUseCase) = ScreenWithoutDatabase(observePreferences) {}

/** Shown instead of the app when the database has not opened. */
@Composable
internal fun DatabaseUnavailableScreen(observePreferences: ObserveAppPreferencesUseCase, onTryAgain: () -> Unit) = ScreenWithoutDatabase(observePreferences) {
  Column(
    modifier = Modifier.safeDrawingPadding().padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
  ) {
    Text(stringResource(R.string.database_open_failed), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Button(onClick = onTryAgain) { Text(stringResource(R.string.database_open_try_again)) }
  }
}

/** Nothing here may need the database; the preferences are not in it. */
@Composable
private fun ScreenWithoutDatabase(observePreferences: ObserveAppPreferencesUseCase, content: @Composable () -> Unit) {
  val preferences by remember(observePreferences) { observePreferences() }.collectAsState(initial = null)
  val shown = preferences ?: return // the window background is showing
  AppThemeFromPreferences(themeMode = shown.themeMode, useDynamicColor = shown.useDynamicColor) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
  }
}
