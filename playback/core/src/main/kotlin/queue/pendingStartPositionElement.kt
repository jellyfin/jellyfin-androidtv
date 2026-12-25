package org.jellyfin.playback.core.queue

import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import kotlin.time.Duration

private val pendingStartPositionKey = ElementKey<Duration>("PendingStartPosition")

/**
 * Use this position to start playing from once. A player backend should set it back to `null` on use.
 */
var QueueEntry.pendingStartPosition by element(pendingStartPositionKey)
