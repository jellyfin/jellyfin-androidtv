package org.jellyfin.playback.core.mediastream

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import org.jellyfin.playback.core.element.elementFlow
import org.jellyfin.playback.core.queue.QueueEntry

private val activeAudioTrackIdKey = ElementKey<String>("ActiveAudioTrackId")

/**
 * Get or set the identifier of the source audio track requested for this [QueueEntry].
 */
var QueueEntry.activeAudioTrackId by element(activeAudioTrackIdKey)

/**
 * Get the flow of [activeAudioTrackId].
 */
val QueueEntry.activeAudioTrackIdFlow by elementFlow(activeAudioTrackIdKey)

/**
 * Get the audio track matching [activeAudioTrackId] in this entry's [mediaStream].
 */
var QueueEntry.activeAudioTrack: MediaStreamAudioTrack?
	get() = mediaStream?.tracks?.filterIsInstance<MediaStreamAudioTrack>()?.firstOrNull { it.id == activeAudioTrackId }
	set(value) {
		activeAudioTrackId = value?.id
	}

/**
 * Get the flow of [activeAudioTrack].
 */
val QueueEntry.activeAudioTrackFlow: Flow<MediaStreamAudioTrack?>
	get() = combine(mediaStreamFlow, activeAudioTrackIdFlow) { mediaStream, activeAudioTrackId ->
		mediaStream?.tracks?.filterIsInstance<MediaStreamAudioTrack>()?.firstOrNull { it.id == activeAudioTrackId }
	}.distinctUntilChanged()
