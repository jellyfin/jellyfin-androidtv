package org.jellyfin.playback.core.queue.order

import kotlin.math.min
import kotlin.random.Random

internal class ShuffleOrderIndexProvider : OrderIndexProvider {
	private val nextIndices = mutableListOf<Int>()

	override fun reset() = nextIndices.clear()

	override fun provideIndices(
		amount: Int,
		size: Int,
		playedIndices: Collection<Int>,
		currentIndex: Int,
	): Collection<Int> {
		if (amount <= 0 || size <= 0) return emptyList()

		val excluded = buildSet {
			addAll(playedIndices)
			if (currentIndex in 0 until size) add(currentIndex)
		}

		nextIndices.removeAll { it !in 0 until size || it in excluded }

		val remainingIndices = (0 until size).filterNotTo(mutableListOf()) {
			it in excluded || it in nextIndices
		}

		val totalAvailable = nextIndices.size + remainingIndices.size
		if (totalAvailable <= 0) return emptyList()

		return List(min(amount, totalAvailable)) { i ->
			if (i <= nextIndices.lastIndex) {
				nextIndices[i]
			} else {
				val index = remainingIndices.removeAt(Random.nextInt(remainingIndices.size))
				nextIndices.add(index)
				index
			}
		}
	}

	override fun notifyRemoved(index: Int) {
		nextIndices.removeAll { it == index }
		nextIndices.replaceAll { if (it > index) it - 1 else it }
	}

	override fun useNextIndex() {
		nextIndices.removeFirstOrNull()
	}
}
