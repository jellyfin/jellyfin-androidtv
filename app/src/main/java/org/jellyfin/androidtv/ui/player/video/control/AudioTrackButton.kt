package org.jellyfin.androidtv.ui.player.video.control

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.popover.Popover
import org.jellyfin.androidtv.ui.base.popover.PopoverMenu
import org.jellyfin.androidtv.ui.base.popover.PopoverMenuItem
import org.jellyfin.androidtv.ui.composable.rememberQueueEntry
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.activeAudioTrack
import org.jellyfin.playback.core.mediastream.activeAudioTrackId
import org.jellyfin.playback.core.mediastream.activeAudioTrackIdFlow
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.mediastream.mediaStreamFlow

@Composable
internal fun AudioTrackButton(
	playbackManager: PlaybackManager,
) {
	val entry by rememberQueueEntry(playbackManager)

	val mediaStream = entry?.run { mediaStreamFlow.collectAsState(mediaStream) }?.value
	val audioTracks = remember(mediaStream) {
		mediaStream?.tracks.orEmpty()
			.filterIsInstance<MediaStreamAudioTrack>()
			.filterNot { it.isExternal }
	}
	if (audioTracks.isEmpty()) return

	val activeTrackId = mediaStream?.queueEntry?.run { activeAudioTrackIdFlow.collectAsState(activeAudioTrackId) }?.value

	Box {
		var expanded by remember(entry) { mutableStateOf(false) }
		IconButton(
			onClick = { expanded = true },
		) {
			Icon(
				imageVector = ImageVector.vectorResource(R.drawable.ic_select_audio),
				contentDescription = stringResource(R.string.lbl_audio_track),
			)
		}

		Popover(
			expanded = expanded,
			onDismissRequest = { expanded = false },
			alignment = Alignment.TopCenter,
			offset = DpOffset(0.dp, (-5).dp),
		) {
			val initialFocus = remember { FocusRequester() }
			val initialTrackIndex = remember(audioTracks) {
				audioTracks.indexOfFirst { it.id == activeTrackId }.coerceAtLeast(0)
			}

			PopoverMenu {
				for ((index, track) in audioTracks.withIndex()) {
					PopoverMenuItem(
						onClick = {
							mediaStream?.queueEntry?.activeAudioTrack = track
							expanded = false
						},
						modifier = if (index == initialTrackIndex) Modifier.focusRequester(initialFocus)
						else Modifier,
						trailingContent = { RadioButton(checked = track.id == activeTrackId) },
						content = {
							Text(
								text = track.title.orEmpty().ifBlank {
									stringResource(R.string.playback_track_number, index + 1)
								},
								maxLines = 2,
								overflow = TextOverflow.Ellipsis,
							)
						},
					)
				}
			}

			LaunchedEffect(initialFocus, initialTrackIndex) { initialFocus.requestFocus() }
		}
	}
}
