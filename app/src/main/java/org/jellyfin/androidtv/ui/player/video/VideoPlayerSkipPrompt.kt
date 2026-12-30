package org.jellyfin.androidtv.ui.player.video

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onVisibilityChanged
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.composable.rememberQueueEntry
import org.jellyfin.androidtv.ui.playback.segment.skipPromptSegment
import org.jellyfin.androidtv.ui.playback.segment.skipPromptSegmentFlow
import org.jellyfin.androidtv.ui.player.base.PlayerOverlayVisibilityState
import org.jellyfin.androidtv.ui.player.video.control.SkipPromptButton
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.playback.core.PlaybackManager
import org.koin.compose.koinInject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun VideoPlayerSkipPrompt(
	playbackManager: PlaybackManager,
	overlayVisibility: PlayerOverlayVisibilityState,
	onRestoreFocus: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val entry by rememberQueueEntry(playbackManager)
	val segment = entry?.run { skipPromptSegmentFlow.collectAsState(skipPromptSegment) }?.value
	val userPreferences = koinInject<UserPreferences>()
	val mediaSegmentSkipPromptTimeout by rememberPreference(userPreferences, UserPreferences.mediaSegmentSkipPromptTimeout)
	val mediaSegmentSkipPromptTimeoutDuration = remember(mediaSegmentSkipPromptTimeout) {
		mediaSegmentSkipPromptTimeout.milliseconds.takeIf { it > Duration.ZERO }
	}
	var dismissed by remember(entry, segment) { mutableStateOf(false) }

	LaunchedEffect(entry, segment) {
		if (segment == null || mediaSegmentSkipPromptTimeoutDuration == null) return@LaunchedEffect
		delay(mediaSegmentSkipPromptTimeoutDuration)
		dismissed = true
	}

	val visible = segment != null && !overlayVisibility.visible && !dismissed

	val focusRequester = remember { FocusRequester() }
	AnimatedVisibility(
		visible = visible,
		modifier = modifier,
		enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
		exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
	) {
		SkipPromptButton(
			playbackManager = playbackManager,
			segment = segment,
			onSkip = { dismissed = true },
			modifier = Modifier
				.focusRequester(focusRequester)
				.onVisibilityChanged { isVisible ->
					if (isVisible) focusRequester.requestFocus()
					else if (!overlayVisibility.visible) onRestoreFocus()
				},
		)
	}

	BackHandler(enabled = visible) { dismissed = true }
}
