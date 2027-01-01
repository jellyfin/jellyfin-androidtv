package org.jellyfin.playback.jellyfin.mediasegment

import org.jellyfin.sdk.model.api.MediaSegmentDto

fun interface MediaSegmentActionRegistry {
	fun getAction(mediaSegment: MediaSegmentDto): MediaSegmentAction

	companion object None : MediaSegmentActionRegistry {
		override fun getAction(mediaSegment: MediaSegmentDto): MediaSegmentAction = MediaSegmentAction.Ignore
	}
}
