package org.jellyfin.androidtv.ui.startup.fragment

import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import androidx.fragment.app.replace
import androidx.fragment.compose.content
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.model.ApiClientErrorLoginState
import org.jellyfin.androidtv.auth.model.AuthenticatedState
import org.jellyfin.androidtv.auth.model.AuthenticatingState
import org.jellyfin.androidtv.auth.model.IncorrectPinState
import org.jellyfin.androidtv.auth.model.LoginState
import org.jellyfin.androidtv.auth.model.PinBlockedState
import org.jellyfin.androidtv.auth.model.RequirePinState
import org.jellyfin.androidtv.auth.model.RequireSignInState
import org.jellyfin.androidtv.auth.model.ServerUnavailableState
import org.jellyfin.androidtv.auth.model.ServerVersionNotSupported
import org.jellyfin.androidtv.auth.repository.ProfileLockRepository
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.pin.PinEntry
import org.jellyfin.androidtv.ui.pin.PinEntryStatus
import org.jellyfin.androidtv.ui.startup.StartupViewModel
import org.jellyfin.androidtv.util.createBundle
import org.jellyfin.sdk.model.serializer.toUUID
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@Composable
private fun UserPinScreen(
	userName: String,
	pinLength: Int?,
	initialDelay: Duration,
	authenticate: (pin: String) -> Flow<LoginState>,
	onUsePassword: () -> Unit,
	onConnectionFailed: () -> Unit,
) {
	val scope = rememberCoroutineScope()
	var status by remember { mutableStateOf(PinEntryStatus.ENTERING) }
	val busy = status == PinEntryStatus.CHECKING || status == PinEntryStatus.ACCEPTED
	var blockedUntil by remember { mutableStateOf(TimeSource.Monotonic.markNow() + initialDelay) }
	var blockedSeconds by remember { mutableLongStateOf(0) }

	LaunchedEffect(blockedUntil) {
		do {
			val remaining = -blockedUntil.elapsedNow()
			blockedSeconds = if (remaining.isPositive()) remaining.inWholeSeconds + 1 else 0
			delay(1.seconds)
		} while (blockedSeconds > 0)
	}

	fun submit(pin: String) {
		status = PinEntryStatus.CHECKING
		scope.launch {
			authenticate(pin).collect { state ->
				status = when (state) {
					AuthenticatingState,
					AuthenticatedState -> PinEntryStatus.ACCEPTED
					IncorrectPinState,
					is PinBlockedState -> PinEntryStatus.REJECTED
					else -> PinEntryStatus.ENTERING
				}

				when (state) {
					is PinBlockedState -> blockedUntil = TimeSource.Monotonic.markNow() + state.remaining
					RequirePinState,
					RequireSignInState -> onUsePassword()
					ServerUnavailableState,
					is ApiClientErrorLoginState,
					is ServerVersionNotSupported -> onConnectionFailed()
					AuthenticatingState,
					AuthenticatedState,
					IncorrectPinState -> Unit
				}
			}
		}
	}

	Column(
		modifier = Modifier
			.fillMaxSize()
			.background(colorResource(R.color.not_quite_black)),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.Center,
	) {
		Text(userName, fontSize = 28.sp, color = JellyfinTheme.colorScheme.onBackground)
		Spacer(Modifier.height(8.dp))
		Text(
			text = when {
				blockedSeconds > 0 -> stringResource(R.string.pin_blocked, DateUtils.formatElapsedTime(blockedSeconds))
				status == PinEntryStatus.ACCEPTED -> stringResource(R.string.pin_correct)
				status == PinEntryStatus.REJECTED -> stringResource(R.string.pin_incorrect)
				else -> stringResource(R.string.pin_enter)
			},
			fontSize = 16.sp,
			color = JellyfinTheme.colorScheme.onBackground,
			modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
		)
		Spacer(Modifier.height(24.dp))
		PinEntry(
			length = pinLength,
			status = status,
			enabled = blockedSeconds == 0L,
			onSubmit = ::submit,
		)
		Spacer(Modifier.height(24.dp))
		Button(onClick = onUsePassword, modifier = Modifier.alpha(if (busy) 0f else 1f)) { Text(stringResource(R.string.pin_use_password)) }
	}
}

class UserPinFragment : Fragment() {
	companion object {
		const val ARG_SERVER_ID = "server_id"
		const val ARG_USER_ID = "user_id"
	}

	private val startupViewModel: StartupViewModel by activityViewModel()
	private val profileLockRepository: ProfileLockRepository by inject()

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		val serverId = requireNotNull(requireArguments().getString(ARG_SERVER_ID)).toUUID()
		val userId = requireNotNull(requireArguments().getString(ARG_USER_ID)).toUUID()
		val server = remember { startupViewModel.getServer(serverId) }
		val user = remember { startupViewModel.users.value.find { it.id == userId } }
		val lock = remember { profileLockRepository.getLock(serverId, userId) }

		if (server == null || user == null || lock == null) {
			LaunchedEffect(Unit) { parentFragmentManager.popBackStack() }
			return@content
		}

		var pinLength by remember { mutableStateOf(lock.pinLength.takeIf { it > 0 }) }

		JellyfinTheme {
			UserPinScreen(
				userName = user.name,
				pinLength = pinLength,
				initialDelay = remember { profileLockRepository.getRemainingDelay(serverId, userId) },
				authenticate = { pin ->
					startupViewModel.authenticatePin(server, user, pin).onEach { state ->
						if (state == IncorrectPinState) {
							pinLength = profileLockRepository.getLock(serverId, userId)?.pinLength?.takeIf { it > 0 }
						}
						if (state == RequireSignInState) {
							Toast.makeText(context, R.string.pin_use_password_instead, Toast.LENGTH_LONG).show()
						}
					}
				},
				onUsePassword = { showPasswordLogin(serverId.toString(), user.name) },
				onConnectionFailed = {
					Toast.makeText(context, R.string.server_connection_failed, Toast.LENGTH_LONG).show()
				},
			)
		}
	}

	private fun showPasswordLogin(serverId: String, userName: String) {
		parentFragmentManager.popBackStack()
		parentFragmentManager.commit {
			replace<UserLoginFragment>(R.id.content_view, null, createBundle {
				putString(UserLoginFragment.ARG_SERVER_ID, serverId)
				putString(UserLoginFragment.ARG_USERNAME, userName)
				putBoolean(UserLoginFragment.ARG_SKIP_QUICKCONNECT, true)
			})
			addToBackStack(null)
		}
	}
}
