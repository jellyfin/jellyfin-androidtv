package org.jellyfin.androidtv.ui.playback.subtitle.secondary

/**
 * When [SecondarySubtitleRenderer] updates its cues while playing, and which position an update uses.
 *
 * Each update is scheduled for the next cue start or end (the boundary). The player's position is only refreshed every few
 * milliseconds, so when the update runs it can report a position slightly before that boundary. Within [BOUNDARY_TOLERANCE_MS]
 * the update uses the boundary as its position, so the cue changes in that update.
 *
 * Kept free of Android classes so it can be unit tested.
 */
internal object SubtitleUpdateSchedule {
	const val MIN_DELAY_MS = 16L
	const val MAX_DELAY_MS = 5_000L
	const val BOUNDARY_TOLERANCE_MS = 40L

	/**
	 * The next update: run it after [delayMs]. [boundaryMs] is the boundary it's for, or null when the delay was capped at
	 * [MAX_DELAY_MS] and the update runs before reaching it.
	 */
	data class Update(val delayMs: Long, val boundaryMs: Long?)

	/**
	 * Returns the next update after [positionMs], for the next boundary at [nextBoundaryMs] and playback [speed].
	 */
	fun next(positionMs: Long, nextBoundaryMs: Long, speed: Float): Update {
		val delayMs = ((nextBoundaryMs - positionMs) / speed).toLong().coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
		val boundaryMs = nextBoundaryMs.takeIf { delayMs < MAX_DELAY_MS }
		return Update(delayMs, boundaryMs)
	}

	/**
	 * Returns the position an update shows cues for: [boundaryMs] when [playerPositionMs] is at most [BOUNDARY_TOLERANCE_MS]
	 * before it, and [playerPositionMs] otherwise. [boundaryMs] is null for updates not scheduled for a boundary.
	 */
	fun positionFor(playerPositionMs: Long, boundaryMs: Long?): Long = when {
		boundaryMs != null && boundaryMs - playerPositionMs in 1..BOUNDARY_TOLERANCE_MS -> boundaryMs
		else -> playerPositionMs
	}
}
