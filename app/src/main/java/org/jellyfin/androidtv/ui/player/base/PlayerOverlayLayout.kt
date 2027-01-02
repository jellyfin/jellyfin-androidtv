package org.jellyfin.androidtv.ui.player.base

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.composable.modifier.overscan
import timber.log.Timber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Composable
fun PlayerOverlayLayout(
	modifier: Modifier = Modifier,
	visibilityState: PlayerOverlayVisibilityState = rememberPlayerOverlayVisibility(),
	header: (@Composable () -> Unit)? = null,
	controls: (@Composable () -> Unit)? = null,
	extraContent: (@Composable () -> Unit)? = null,
) {
	val focusRequester = remember { FocusRequester() }
	var hasFocus by remember { mutableStateOf(false) }
	val lifecycle = LocalLifecycleOwner.current.lifecycle

	LaunchedEffect(visibilityState.visible, hasFocus, lifecycle) {
		if (!visibilityState.visible && !hasFocus) lifecycle.withResumed {
			if (!hasFocus) focusRequester.requestFocus()
		}
	}

	Box(
		modifier = modifier
			.fillMaxSize()
			.focusRequester(focusRequester)
			.onFocusChanged { hasFocus = it.hasFocus }
			.focusable()
			.onKeyEvent {
				// Close when pressing back
				if (it.key == Key.Back) {
					if (visibilityState.visible && it.type == KeyEventType.KeyUp && !it.nativeKeyEvent.isCanceled) visibilityState.hide()
					return@onKeyEvent visibilityState.visible
				}

				// Reset hide timer on key presses
				if (visibilityState.visible) visibilityState.show()

				// Open overlay on any non-system key press
				if (it.type == KeyEventType.KeyDown && !it.nativeKeyEvent.isSystem && !visibilityState.visible) {
					visibilityState.show()
					true
				} else {
					false
				}
			}
	) {
		BackHandler(enabled = visibilityState.visible, onBack = visibilityState.hide)

		if (header != null) {
			AnimatedVisibility(
				visible = visibilityState.visible,
				modifier = Modifier
					.align(Alignment.TopCenter),
				enter = slideInVertically() + fadeIn(),
				exit = slideOutVertically() + fadeOut(),
			) {
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.fillMaxHeight(1f / 3)
						.background(
							brush = Brush.verticalGradient(
								colors = listOf(
									Color.Black.copy(alpha = 0.8f),
									Color.Transparent,
								)
							)
						)
						.overscan()
				) {
					header()
				}
			}
		}

		if (controls != null) {
			AnimatedVisibility(
				visible = visibilityState.visible,
				modifier = Modifier
					.align(Alignment.BottomCenter),
				enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
				exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
			) {
				// Focus trap to detect when controls need to be closed by moving the focus up
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.height(0.dp)
						.focusTarget()
				)

				Box(
					contentAlignment = Alignment.BottomCenter,
					modifier = Modifier
						.fillMaxWidth()
						.focusProperties {
							// Hide overlay when focus is moved out by going up
							onExit = {
								if (requestedFocusDirection == FocusDirection.Up) {
									Timber.i("Hide reason: focus moved up")
									visibilityState.hide()
									cancelFocusChange()
								}
							}
						}
						.focusGroup(),
				) {
					Box(
						modifier = Modifier
							.fillMaxWidth()
							.fillMaxHeight(1f / 3)
							.background(
								brush = Brush.verticalGradient(
									colors = listOf(
										Color.Transparent,
										Color.Black.copy(alpha = 0.8f),
									)
								)
							)
					)

					Box(modifier = Modifier.overscan()) {
						JellyfinTheme(
							colorScheme = JellyfinTheme.colorScheme.copy(
								button = Color.Transparent
							)
						) {
							controls()
						}
					}
				}
			}
		}

		if (extraContent != null) extraContent()
	}
}

data class PlayerOverlayVisibilityState(
	val visible: Boolean,

	val toggle: () -> Unit,
	val show: () -> Unit,
	val hide: () -> Unit,
)

@Composable
fun rememberPlayerOverlayVisibility(
	timeout: Duration = 5.seconds,
): PlayerOverlayVisibilityState {
	val scope = rememberCoroutineScope()
	var timerVisible by remember { mutableStateOf(false) }
	var timerJob by remember { mutableStateOf<Job?>(null) }

	fun show() {
		timerJob?.cancel()
		timerVisible = true
		timerJob = scope.launch {
			delay(timeout)
			timerVisible = false
		}
	}

	fun hide() {
		timerJob?.cancel()
		timerJob = null
		timerVisible = false
	}

	fun toggle() {
		if (timerVisible) hide()
		else show()
	}

	// Force visibility when not the active window, reset timer when it changes
	// to make sure popups keep the overlay visible
	val windowInfo = LocalWindowInfo.current
	val visible = timerVisible || !windowInfo.isWindowFocused

	var previousIsWindowFocused by remember { mutableStateOf(windowInfo.isWindowFocused) }
	LaunchedEffect(windowInfo.isWindowFocused) {
		if (windowInfo.isWindowFocused != previousIsWindowFocused) show()
		previousIsWindowFocused = windowInfo.isWindowFocused
	}

	return PlayerOverlayVisibilityState(
		visible = visible,
		toggle = ::toggle,
		show = ::show,
		hide = ::hide,
	)
}
