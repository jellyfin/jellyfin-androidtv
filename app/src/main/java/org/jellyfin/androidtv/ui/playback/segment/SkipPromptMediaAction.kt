package org.jellyfin.androidtv.ui.playback.segment

import org.jellyfin.androidtv.util.sdk.end
import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import org.jellyfin.playback.core.element.elementFlow
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.timedevent.BlockActivation
import org.jellyfin.sdk.model.api.MediaSegmentDto
import kotlin.time.Duration
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentAction as Action

private val skipPromptSegmentKey = ElementKey<MediaSegmentDto>("SkipPromptSegment")

/**
 * Get or set the [Duration] that the skip prompt should skip to.
 */
var QueueEntry.skipPromptSegment by element(skipPromptSegmentKey)

/**
 * Get the [skipPromptSegment] value as flow.
 */
val QueueEntry.skipPromptSegmentFlow by elementFlow(skipPromptSegmentKey)

/**
 * An [Action] implementation that activates and deactivates the "skip prompt" in the user interface.
 */
class SkipPromptMediaAction(
	private val segment: MediaSegmentDto,
) : Action.CustomBlock {
	override fun onActivate(entry: QueueEntry, metadata: BlockActivation) {
		val currentSegment = entry.skipPromptSegment
		if (currentSegment != null && currentSegment.end > segment.end) return
		entry.skipPromptSegment = segment
	}

	override fun onDeactivate(entry: QueueEntry, metadata: BlockActivation) {
		if (entry.skipPromptSegment?.id == segment.id) entry.skipPromptSegment = null
	}
}
