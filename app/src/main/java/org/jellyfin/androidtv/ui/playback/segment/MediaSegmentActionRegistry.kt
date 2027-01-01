package org.jellyfin.androidtv.ui.playback.segment

import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentAction as Action
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentActionRegistry as ActionRegistry

class MediaSegmentActionRegistry(
	private val repository: MediaSegmentRepository,
) : ActionRegistry {
	override fun getAction(
		mediaSegment: MediaSegmentDto,
	): Action = when (repository.getMediaSegmentAction(mediaSegment)) {
		MediaSegmentAction.NOTHING -> Action.Ignore
		MediaSegmentAction.SKIP -> Action.Skip
		MediaSegmentAction.ASK_TO_SKIP -> SkipPromptMediaAction(mediaSegment)
	}
}
