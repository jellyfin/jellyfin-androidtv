package org.jellyfin.playback.jellyfin.mediastream

import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import org.jellyfin.playback.core.element.elementFlow
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.sdk.model.api.MediaSourceInfo

private val mediaSourceKey = ElementKey<MediaSourceInfo>("MediaSource")

/**
 * Get or set the [MediaSourceInfo] for this [QueueEntry].
 */
var QueueEntry.mediaSource by element(mediaSourceKey)

/**
 * Get the [MediaSourceInfo] flow for this [QueueEntry].
 */
val QueueEntry.mediaSourceFlow by elementFlow(mediaSourceKey)
