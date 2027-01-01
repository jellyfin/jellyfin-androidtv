package org.jellyfin.androidtv.ui.player.video.control

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.util.sdk.end
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType

@Composable
internal fun SkipPromptButton(
	playbackManager: PlaybackManager,
	segment: MediaSegmentDto?,
	onSkip: () -> Unit,
	modifier: Modifier = Modifier,
) {
	var lastSegment by remember { mutableStateOf(segment) }
	SideEffect { if (segment != null) lastSegment = segment }

	Button(
		onClick = {
			if (segment != null) {
				playbackManager.state.seek(segment.end)
				playbackManager.state.play()
				onSkip()
			}
		},
		modifier = modifier,
	) {
		Icon(
			imageVector = ImageVector.vectorResource(R.drawable.ic_skip_segment),
			contentDescription = null,
		)
		Spacer(Modifier.width(8.dp))
		Text(
			text = stringResource(
				id = when (lastSegment?.type) {
					MediaSegmentType.COMMERCIAL -> R.string.segment_skip_commercial
					MediaSegmentType.INTRO -> R.string.segment_skip_intro
					MediaSegmentType.OUTRO -> R.string.segment_skip_outro
					MediaSegmentType.PREVIEW -> R.string.segment_skip_preview
					MediaSegmentType.RECAP -> R.string.segment_skip_recap
					MediaSegmentType.UNKNOWN -> R.string.segment_action_skip
					null -> R.string.segment_action_skip
				}
			)
		)
	}
}
