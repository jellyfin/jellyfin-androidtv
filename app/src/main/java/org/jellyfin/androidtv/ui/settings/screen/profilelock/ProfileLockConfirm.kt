package org.jellyfin.androidtv.ui.settings.screen.profilelock

import android.text.format.DateUtils
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.PinResult
import org.jellyfin.androidtv.auth.repository.ProfileLockRepository
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.pin.PinEntry
import org.jellyfin.androidtv.ui.pin.PinEntryStatus
import org.koin.compose.koinInject
import java.util.UUID

private const val PASSWORD_INPUT_WIDTH = 0.6f

@Composable
fun ProfileLockConfirm(
	serverId: UUID,
	userId: UUID,
	onConfirmed: () -> Unit,
) {
	var usePassword by remember { mutableStateOf(false) }
	var message by remember { mutableStateOf<String?>(null) }

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(12.dp),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		ListSection(
			overlineContent = { Text(stringResource(R.string.profile_lock).uppercase()) },
			headingContent = {
				Text(stringResource(if (usePassword) R.string.profile_lock_confirm_password else R.string.profile_lock_confirm_pin))
			},
			captionContent = message?.let { { Text(it) } },
		)
		Spacer(Modifier.height(24.dp))

		if (usePassword) {
			PasswordConfirm(userId, onConfirmed, onMessage = { message = it })
		} else {
			PinConfirm(
				serverId = serverId,
				userId = userId,
				onConfirmed = onConfirmed,
				onMessage = { message = it },
				onPasswordRequired = { usePassword = true },
			)
			Spacer(Modifier.height(24.dp))
			ListButton(
				headingContent = { Text(stringResource(R.string.pin_use_password)) },
				onClick = {
					message = null
					usePassword = true
				},
				modifier = Modifier.focusKey("use_password"),
			)
		}
	}
}

@Composable
private fun PinConfirm(
	serverId: UUID,
	userId: UUID,
	onConfirmed: () -> Unit,
	onMessage: (String?) -> Unit,
	onPasswordRequired: () -> Unit,
) {
	val scope = rememberCoroutineScope()
	val profileLockRepository = koinInject<ProfileLockRepository>()
	var status by remember { mutableStateOf(PinEntryStatus.ENTERING) }
	val incorrect = stringResource(R.string.pin_incorrect)
	val blocked = stringResource(R.string.pin_blocked)
	val unavailable = stringResource(R.string.server_connection_failed)
	val passwordRequired = stringResource(R.string.pin_use_password_instead)

	PinEntry(
		length = profileLockRepository.getLock(serverId, userId)?.pinLength?.takeIf { it > 0 },
		status = status,
		onSubmit = { pin ->
			status = PinEntryStatus.CHECKING
			scope.launch {
				val result = profileLockRepository.verifyPin(serverId, userId, pin)
				status = if (result == PinResult.Correct) PinEntryStatus.ACCEPTED else PinEntryStatus.REJECTED
				when (result) {
					PinResult.Correct -> onConfirmed()
					PinResult.Incorrect -> onMessage(incorrect)
					is PinResult.Blocked -> onMessage(blocked.format(DateUtils.formatElapsedTime(result.remaining.inWholeSeconds)))
					PinResult.ServerUnavailable -> onMessage(unavailable)
					PinResult.PasswordRequired -> {
						onMessage(passwordRequired)
						onPasswordRequired()
					}
				}
			}
		},
	)
}

@Composable
private fun PasswordConfirm(
	userId: UUID,
	onConfirmed: () -> Unit,
	onMessage: (String?) -> Unit,
) {
	val scope = rememberCoroutineScope()
	val authenticationRepository = koinInject<AuthenticationRepository>()
	val serverRepository = koinInject<ServerRepository>()
	val userRepository = koinInject<UserRepository>()
	var password by remember { mutableStateOf("") }
	var checking by remember { mutableStateOf(false) }
	val incorrect = stringResource(R.string.password_incorrect)
	val unavailable = stringResource(R.string.server_connection_failed)

	fun submit() {
		val server = serverRepository.currentServer.value ?: return
		val username = userRepository.currentUser.value?.name ?: return
		if (checking) return
		checking = true
		scope.launch {
			when (authenticationRepository.verifyPassword(server, userId, username, password)) {
				true -> onConfirmed()
				false -> onMessage(incorrect)
				null -> onMessage(unavailable)
			}
			password = ""
			checking = false
		}
	}

	PasswordInput(
		value = password,
		onValueChange = { password = it },
		onSubmit = ::submit,
	)
}

@Composable
private fun PasswordInput(
	value: String,
	onValueChange: (String) -> Unit,
	onSubmit: () -> Unit,
) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val color = when {
		focused -> JellyfinTheme.colorScheme.inputFocused to JellyfinTheme.colorScheme.onInputFocused
		else -> JellyfinTheme.colorScheme.input to JellyfinTheme.colorScheme.onInput
	}

	ProvideTextStyle(LocalTextStyle.current.copy(color = color.second, fontSize = 16.sp)) {
		BasicTextField(
			value = value,
			onValueChange = onValueChange,
			singleLine = true,
			interactionSource = interactionSource,
			visualTransformation = PasswordVisualTransformation(),
			keyboardActions = KeyboardActions { onSubmit() },
			keyboardOptions = KeyboardOptions.Default.copy(
				keyboardType = KeyboardType.Password,
				imeAction = ImeAction.Done,
				autoCorrectEnabled = false,
				showKeyboardOnFocus = true,
			),
			textStyle = LocalTextStyle.current,
			cursorBrush = SolidColor(color.first),
			modifier = Modifier
				.fillMaxWidth(PASSWORD_INPUT_WIDTH)
				.border(2.dp, color.first, RoundedCornerShape(percent = 30))
				.padding(12.dp),
		)
	}
}
