package org.jellyfin.androidtv.ui.settings.screen.profilelock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ProfileLockRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.LocalInteractionTracker
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsProfileLockScreen() {
	val router = LocalRouter.current
	val scope = rememberCoroutineScope()
	val interactionTracker = LocalInteractionTracker.current
	val sessionRepository = koinInject<SessionRepository>()
	val userRepository = koinInject<UserRepository>()
	val profileLockRepository = koinInject<ProfileLockRepository>()
	val session = remember { sessionRepository.currentSession.value } ?: return
	val lock = profileLockRepository.getLock(session.serverId, session.userId)

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(userRepository.currentUser.value?.name.orEmpty().uppercase()) },
				headingContent = { Text(stringResource(R.string.profile_lock)) },
				captionContent = { Text(stringResource(R.string.profile_lock_description)) },
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(if (lock == null) R.string.pin_set else R.string.pin_change)) },
				onClick = { router.push(Routes.PROFILE_LOCK_PIN) },
				modifier = Modifier.focusKey(Routes.PROFILE_LOCK_PIN),
			)
		}

		if (lock != null) {
			item {
				ListButton(
					headingContent = { Text(stringResource(R.string.profile_lock_timeout)) },
					captionContent = { Text(formatLockTimeout(lock.idleTimeout)) },
					onClick = { router.push(Routes.PROFILE_LOCK_TIMEOUT) },
					modifier = Modifier.focusKey(Routes.PROFILE_LOCK_TIMEOUT),
				)
			}

			item {
				ListButton(
					leadingContent = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
					headingContent = { Text(stringResource(R.string.pin_remove)) },
					onClick = {
						scope.launch {
							profileLockRepository.removePin(session.serverId, session.userId)
							interactionTracker()
							router.back()
						}
					},
					modifier = Modifier.focusKey("remove_pin"),
				)
			}
		}
	}
}
