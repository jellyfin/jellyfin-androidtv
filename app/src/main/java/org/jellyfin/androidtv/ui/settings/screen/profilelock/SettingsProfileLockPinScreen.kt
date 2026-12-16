package org.jellyfin.androidtv.ui.settings.screen.profilelock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ProfileLockRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.ui.base.LocalInteractionTracker
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.pin.PinEntry
import org.jellyfin.androidtv.ui.pin.PinEntryStatus
import org.koin.compose.koinInject

@Composable
fun SettingsProfileLockPinScreen() {
	val router = LocalRouter.current
	val scope = rememberCoroutineScope()
	val interactionTracker = LocalInteractionTracker.current
	val sessionRepository = koinInject<SessionRepository>()
	val profileLockRepository = koinInject<ProfileLockRepository>()
	val workManager = koinInject<WorkManager>()
	val session = remember { sessionRepository.currentSession.value } ?: return
	var chosenPin by remember { mutableStateOf<String?>(null) }
	var mismatch by remember { mutableStateOf(false) }
	var saving by remember { mutableStateOf(false) }

	fun submit(pin: String) {
		mismatch = chosenPin != null && chosenPin != pin
		when (chosenPin) {
			null -> chosenPin = pin
			pin -> scope.launch {
				saving = true
				profileLockRepository.setPin(session.serverId, session.userId, pin)
				interactionTracker()
				workManager.enqueue(OneTimeWorkRequestBuilder<LeanbackChannelWorker>().build())
				router.back()
			}
			else -> chosenPin = null
		}
	}

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(12.dp),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		ListSection(
			overlineContent = { Text(stringResource(R.string.profile_lock).uppercase()) },
			headingContent = { Text(stringResource(if (chosenPin == null) R.string.pin_choose else R.string.pin_repeat)) },
			captionContent = { Text(stringResource(if (mismatch) R.string.pin_mismatch else R.string.pin_choose_description)) },
		)
		Spacer(Modifier.height(24.dp))
		key(chosenPin) {
			PinEntry(
				length = chosenPin?.length,
				onSubmit = ::submit,
				status = if (saving) PinEntryStatus.ACCEPTED else PinEntryStatus.ENTERING,
			)
		}
	}
}
