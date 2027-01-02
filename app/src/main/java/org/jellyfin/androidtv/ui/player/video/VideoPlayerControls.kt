package org.jellyfin.androidtv.ui.player.video

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.player.base.PlayerSeekbar
import org.jellyfin.androidtv.ui.player.video.control.AudioTrackButton
import org.jellyfin.androidtv.ui.player.video.control.FastForwardButton
import org.jellyfin.androidtv.ui.player.video.control.MoreOptionsButton
import org.jellyfin.androidtv.ui.player.video.control.NextEntryButton
import org.jellyfin.androidtv.ui.player.video.control.PlayPauseButton
import org.jellyfin.androidtv.ui.player.video.control.PlaybackInfoButton
import org.jellyfin.androidtv.ui.player.video.control.PlaybackSpeedButton
import org.jellyfin.androidtv.ui.player.video.control.PositionText
import org.jellyfin.androidtv.ui.player.video.control.PreviousEntryButton
import org.jellyfin.androidtv.ui.player.video.control.RewindButton
import org.jellyfin.androidtv.ui.player.video.control.SkipPromptRow
import org.jellyfin.playback.core.PlaybackManager
import org.koin.compose.koinInject

@Composable
fun VideoPlayerControls(
	playbackManager: PlaybackManager = koinInject(),
	hideOverlay: () -> Unit,
	onPlaybackInfoClick: () -> Unit = {},
) {
	val playState by playbackManager.state.playState.collectAsState()

	Column(
		verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
	) {
		SkipPromptRow(playbackManager, hideOverlay = hideOverlay)

		Row(
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			modifier = Modifier
				.focusRestorer()
				.focusGroup()
		) {
			PlayPauseButton(playbackManager, playState)
			RewindButton(playbackManager)
			FastForwardButton(playbackManager)

			Spacer(Modifier.weight(1f))

			AudioTrackButton(playbackManager)
			PlaybackSpeedButton(playbackManager)
			PlaybackInfoButton(onClick = onPlaybackInfoClick)

			MoreOptionsButton {
				PreviousEntryButton(playbackManager)
				NextEntryButton(playbackManager)
			}
		}

		PlayerSeekbar(
			playbackManager = playbackManager,
			modifier = Modifier
				.fillMaxWidth()
				.height(4.dp)
		)

		Row(
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			modifier = Modifier
				.focusRestorer()
				.focusGroup()
		) {
			Spacer(Modifier.weight(1f))
			PositionText(playbackManager)
		}
	}
}
