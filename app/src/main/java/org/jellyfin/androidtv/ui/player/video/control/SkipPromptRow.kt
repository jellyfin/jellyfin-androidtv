package org.jellyfin.androidtv.ui.player.video.control

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.jellyfin.androidtv.ui.composable.rememberQueueEntry
import org.jellyfin.androidtv.ui.playback.segment.skipPromptSegment
import org.jellyfin.androidtv.ui.playback.segment.skipPromptSegmentFlow
import org.jellyfin.playback.core.PlaybackManager

@Composable
internal fun SkipPromptRow(
	playbackManager: PlaybackManager,
	hideOverlay: () -> Unit,
) {
	val entry by rememberQueueEntry(playbackManager)
	val segment = entry?.run { skipPromptSegmentFlow.collectAsState(skipPromptSegment) }?.value

	AnimatedVisibility(
		visible = segment != null,
		enter = fadeIn(),
		exit = fadeOut(),
	) {
		SkipPromptButton(
			playbackManager = playbackManager,
			segment = segment,
			onSkip = hideOverlay,
		)
	}
}
