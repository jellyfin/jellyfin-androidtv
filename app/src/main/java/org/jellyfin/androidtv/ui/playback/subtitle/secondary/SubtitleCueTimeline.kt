package org.jellyfin.androidtv.ui.playback.subtitle.secondary

/**
 * The cues of one subtitle track, sorted by time, with fast lookups by playback position.
 *
 * Each [Entry] is shown from its start time (inclusive) until its end time (exclusive). Entries may overlap, in which case all
 * of them are active at the same time. Entries that end before or when they start are ignored.
 *
 * [timeOffsetMs] shifts every entry by that amount: a positive offset shows the subtitles later. Positions passed to and
 * returned from this class are always playback positions, with the offset already applied.
 *
 * The cue type [T] is generic so the timeline has no Android dependencies. The player uses Media3's `Cue`.
 */
class SubtitleCueTimeline<T>(
	entries: Collection<Entry<T>>,
	private val timeOffsetMs: Long = 0,
) {
	data class Entry<T>(
		val startMs: Long,
		val endMs: Long,
		val cues: List<T>,
	)

	// Sorted by start time
	private val entries: List<Entry<T>> = entries
		.filter { it.endMs > it.startMs }
		.sortedBy { it.startMs }

	private val startTimes: LongArray = LongArray(this.entries.size) { this.entries[it].startMs }

	// The latest end time of the entries up to and including each index, used to stop looking back for overlapping entries
	private val maxEndTimes: LongArray = LongArray(this.entries.size).also { maxEnds ->
		var maxEnd = Long.MIN_VALUE
		this.entries.forEachIndexed { index, entry ->
			maxEnd = maxOf(maxEnd, entry.endMs)
			maxEnds[index] = maxEnd
		}
	}

	// Every distinct start and end time, sorted
	private val boundaries: LongArray = this.entries
		.flatMap { listOf(it.startMs, it.endMs) }
		.distinct()
		.sorted()
		.toLongArray()

	val isEmpty: Boolean get() = entries.isEmpty()

	/**
	 * Returns the cues to show at [positionMs], in the order of their entries' start times. Returns an empty list between cues.
	 */
	fun cuesAt(positionMs: Long): List<T> {
		val time = positionMs - timeOffsetMs

		// Entries after this index start later than time
		var index = countAtOrBefore(startTimes, time) - 1
		if (index < 0) return emptyList()

		val active = ArrayDeque<Entry<T>>()
		while (index >= 0 && maxEndTimes[index] > time) {
			val entry = entries[index]
			if (entry.endMs > time) active.addFirst(entry)
			index--
		}

		return active.flatMap { it.cues }
	}

	/**
	 * Returns the next playback position after [positionMs] where a cue starts or ends, or null when nothing changes after it.
	 */
	fun nextBoundaryAfter(positionMs: Long): Long? {
		val time = positionMs - timeOffsetMs
		val index = countAtOrBefore(boundaries, time)
		return if (index < boundaries.size) boundaries[index] + timeOffsetMs else null
	}

	private companion object {
		/**
		 * Returns how many values in the sorted [values] are less than or equal to [time].
		 */
		fun countAtOrBefore(values: LongArray, time: Long): Int {
			var low = 0
			var high = values.size
			while (low < high) {
				val mid = (low + high) ushr 1
				if (values[mid] <= time) low = mid + 1 else high = mid
			}
			return low
		}
	}
}
