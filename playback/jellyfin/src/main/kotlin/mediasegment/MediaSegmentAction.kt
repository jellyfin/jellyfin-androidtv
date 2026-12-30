package org.jellyfin.playback.jellyfin.mediasegment

import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.timedevent.BlockActivation

sealed interface MediaSegmentAction {
	data object Ignore : MediaSegmentAction
	data object Skip : MediaSegmentAction

	interface CustomInstant : MediaSegmentAction {
		fun onActivate(entry: QueueEntry)
	}

	interface CustomBlock : MediaSegmentAction {
		fun onActivate(entry: QueueEntry, metadata: BlockActivation)
		fun onDeactivate(entry: QueueEntry, metadata: BlockActivation)
	}
}
