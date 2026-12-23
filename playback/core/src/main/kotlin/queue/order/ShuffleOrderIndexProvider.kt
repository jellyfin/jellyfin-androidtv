package org.jellyfin.playback.core.queue.order

internal class ShuffleOrderIndexProvider : OrderIndexProvider {
	private val nextIndices = mutableListOf<Int>()

	@Synchronized
	override fun reset() = nextIndices.clear()

	@Synchronized
	override fun provideIndices(
		amount: Int,
		size: Int,
		playedIndices: Collection<Int>,
		currentIndex: Int,
	): Collection<Int> {
		if (amount <= 0) return emptyList()

		// Warning: playedIndices may be mutated while we run. Only do searches which are thread-safe.
		val candidates = (0 until size).filter { it != currentIndex && it !in playedIndices }.toMutableSet()

		nextIndices.retainAll(candidates)

		if (nextIndices.size < amount) {
			candidates.removeAll(nextIndices)
			val additionalRequired = amount - nextIndices.size
			nextIndices.addAll(candidates.shuffled().take(additionalRequired))
		}

		return nextIndices.take(amount)
	}

	@Synchronized
	override fun notifyRemoved(index: Int) {
		nextIndices.removeAll { it == index }
		nextIndices.replaceAll { if (it > index) it - 1 else it }
	}

	@Synchronized
	override fun useNextIndex() {
		nextIndices.removeFirstOrNull()
	}
}
