package org.jellyfin.playback.media3.exoplayer.mapping

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import org.jellyfin.playback.core.mediastream.MediaStream
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import timber.log.Timber

@OptIn(UnstableApi::class)
internal fun findAudioTrackOverride(stream: MediaStream, playerTracks: Tracks, audioTrackId: String): TrackSelectionOverride? {
	val audioTracks = stream.tracks
		.filterIsInstance<MediaStreamAudioTrack>()
		.filterNot { it.isExternal }

	val index = audioTracks.indexOfFirst { it.id == audioTrackId }
	if (index < 0) {
		Timber.d("Unable to find audio track $audioTrackId")
		return null
	}

	val audioGroups = playerTracks.groups
		.filter { it.type == C.TRACK_TYPE_AUDIO }
		.sortedBy { it.mediaTrackGroup.id.substringAfterLast(':').toIntOrNull() ?: Int.MAX_VALUE }
	val audioGroup = audioGroups.getOrNull(index)

	if (audioGroup == null) {
		Timber.d("Unable to map track $audioTrackId")
		return null
	}

	return TrackSelectionOverride(audioGroup.mediaTrackGroup, 0)
}
