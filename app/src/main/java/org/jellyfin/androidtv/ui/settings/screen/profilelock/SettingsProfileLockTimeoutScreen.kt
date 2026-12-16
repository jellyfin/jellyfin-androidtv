package org.jellyfin.androidtv.ui.settings.screen.profilelock

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ProfileLockRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.ui.base.LocalInteractionTracker
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.util.getQuantityString
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

private val TimeoutOptions = listOf(1, 2, 5, 10, 15, 30, 60).map { it.minutes }

@Composable
@ReadOnlyComposable
fun formatLockTimeout(timeout: Long) =
	LocalContext.current.getQuantityString(R.plurals.minutes, timeout.milliseconds.inWholeMinutes)

@Composable
fun SettingsProfileLockTimeoutScreen() {
	val router = LocalRouter.current
	val scope = rememberCoroutineScope()
	val interactionTracker = LocalInteractionTracker.current
	val sessionRepository = koinInject<SessionRepository>()
	val profileLockRepository = koinInject<ProfileLockRepository>()
	val session = remember { sessionRepository.currentSession.value } ?: return
	val current = profileLockRepository.getLock(session.serverId, session.userId)?.idleTimeout

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.profile_lock).uppercase()) },
				headingContent = { Text(stringResource(R.string.profile_lock_timeout)) },
				captionContent = { Text(stringResource(R.string.profile_lock_timeout_description)) },
			)
		}

		items(TimeoutOptions) { timeout ->
			val selected = timeout.inWholeMilliseconds == current
			ListButton(
				headingContent = { Text(formatLockTimeout(timeout.inWholeMilliseconds)) },
				trailingContent = { RadioButton(checked = selected) },
				onClick = {
					scope.launch {
						profileLockRepository.setIdleTimeout(session.serverId, session.userId, timeout)
						interactionTracker()
						router.back()
					}
				},
				modifier = Modifier.focusKey("timeout_${timeout.inWholeMinutes}", initialFocus = selected),
			)
		}
	}
}
