package org.jellyfin.playback.core.mediastream

import org.jellyfin.playback.core.queue.QueueEntry

/**
 * Determine the media stream for a given queue item.
 */
interface MediaStreamResolver {
	/**
	 * Resolve the [MediaStream] for a [QueueEntry] and set is on the entries [QueueEntry.mediaStream] element.
	 * Leave the entry unchanged if no stream can be resolved.
	 */
	suspend fun resolveStream(queueEntry: QueueEntry)
}
