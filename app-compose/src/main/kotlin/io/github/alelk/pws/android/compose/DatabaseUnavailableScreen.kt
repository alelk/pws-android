@file:Suppress("ktlint:standard:function-naming") // composables

package io.github.alelk.pws.android.compose

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.alelk.pws.database.DatabaseFailure
import io.github.alelk.pws.domain.preferences.usecase.ObserveAppPreferencesUseCase
import io.github.alelk.pws.features.app.AppThemeFromPreferences
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/** What is shown while the database is being opened: an empty screen in the user's theme, like the one of `AppRoot` before its gate. */
@Composable
internal fun DatabaseOpeningScreen(observePreferences: ObserveAppPreferencesUseCase) = ScreenWithoutDatabase(observePreferences) {}

/**
 * Shown instead of the app when the database has not opened: why, and what the user can do.
 *
 * @param onShown the user has [failed] before their eyes
 * @param onStartAfresh the user has confirmed it
 */
@Composable
internal fun DatabaseUnavailableScreen(
  observePreferences: ObserveAppPreferencesUseCase,
  failed: DatabaseState.Failed,
  onShown: () -> Unit,
  onTryAgain: () -> Unit,
  onStartAfresh: () -> Unit,
) = ScreenWithoutDatabase(observePreferences) {
  // Runs with a frame of the window, so not while the activity is in the background.
  LaunchedEffect(Unit) { onShown() }
  // Not saved: a recreated activity asks again.
  var isAsking by remember(failed) { mutableStateOf(false) }
  val copyMadeAt = failed.startAfresh?.copyMadeAt?.let { dateText(it) }
  Column(
    modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
  ) {
    Text(stringResource(R.string.database_open_failed), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Text(stringResource(failed.explanation()), textAlign = TextAlign.Center)
    if (failed.startAfresh != null) {
      val copy = copyMadeAt?.let { stringResource(R.string.database_copy_found, it) } ?: stringResource(R.string.database_copy_missing)
      Text(copy, textAlign = TextAlign.Center)
    }
    if (failed.isNotStartedAfresh) {
      Text(stringResource(R.string.database_start_afresh_failed), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
    }
    Button(onClick = onTryAgain) { Text(stringResource(R.string.database_open_try_again)) }
    if (failed.startAfresh != null) {
      TextButton(onClick = { isAsking = true }) { Text(stringResource(R.string.database_start_afresh)) }
    }
  }
  if (isAsking) {
    StartAfreshDialog(
      copyMadeAt = copyMadeAt,
      onCancel = { isAsking = false },
      onConfirm = {
        isAsking = false
        onStartAfresh()
      },
    )
  }
}

@Composable
private fun StartAfreshDialog(copyMadeAt: String?, onCancel: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
  onDismissRequest = onCancel,
  title = { Text(stringResource(R.string.database_start_afresh_title)) },
  text = {
    val message = copyMadeAt?.let { stringResource(R.string.database_start_afresh_with_copy, it) }
      ?: stringResource(R.string.database_start_afresh_without_copy)
    Text(message, modifier = Modifier.verticalScroll(rememberScrollState()))
  },
  confirmButton = {
    TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
      Text(stringResource(R.string.database_start_afresh))
    }
  },
  dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.database_start_afresh_cancel)) } },
)

/** What is final is said to be so only together with the way out of it: without the offer something is not read now. */
@StringRes
internal fun DatabaseState.Failed.explanation(): Int = when {
  reason == DatabaseFailure.NoSpace -> R.string.database_no_space
  reason == DatabaseFailure.KeyUnavailable || startAfresh == null -> R.string.database_temporary_failure
  else -> R.string.database_unreadable
}

@Composable
private fun dateText(date: LocalDateTime): String = DateUtils.formatDateTime(
  LocalContext.current,
  date.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds(),
  DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR,
)

/** Nothing here may need the database; the preferences are not in it. */
@Composable
private fun ScreenWithoutDatabase(observePreferences: ObserveAppPreferencesUseCase, content: @Composable () -> Unit) {
  val preferences by remember(observePreferences) { observePreferences() }.collectAsState(initial = null)
  val shown = preferences ?: return // the window background is showing
  AppThemeFromPreferences(themeMode = shown.themeMode, useDynamicColor = shown.useDynamicColor) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
  }
}
