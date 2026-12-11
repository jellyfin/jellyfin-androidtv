package org.jellyfin.playback.core.queue.order

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.shouldBe
import org.jellyfin.playback.core.queue.Queue

class ShuffleOrderIndexProviderTests : FunSpec({
	test("provideIndices returns only valid indices in 0 until size without duplicates or currentIndex") {
		val size = 5
		repeat(50) {
			val provider = ShuffleOrderIndexProvider()
			val result = provider.provideIndices(
				amount = 10,
				size = size,
				playedIndices = emptyList(),
				currentIndex = 0,
			).toList()

			result shouldHaveSize (size - 1)
			result.distinct() shouldHaveSize (size - 1)
			result shouldNotContain 0
			result.forEach { it shouldBeInRange (0 until size) }
		}
	}

	test("provideIndices is idempotent across repeated peeks including single cached entry") {
		val provider = ShuffleOrderIndexProvider()

		val first = provider.provideIndices(
			amount = 1,
			size = 4,
			playedIndices = listOf(0),
			currentIndex = 0,
		).toList()
		val second = provider.provideIndices(
			amount = 1,
			size = 4,
			playedIndices = listOf(0),
			currentIndex = 0,
		).toList()

		second shouldContainExactly first
	}

	test("stepping through provideIndices and useNextIndex visits every remaining entry exactly once") {
		val size = 6
		repeat(20) {
			val provider = ShuffleOrderIndexProvider()
			val played = mutableListOf<Int>()
			var current = 0
			val visited = mutableListOf(current)

			while (true) {
				val peeked = provider.provideIndices(1, size, played, current).firstOrNull() ?: break
				val next = provider.provideIndices(1, size, played, current).first()
				next shouldBe peeked

				provider.useNextIndex()
				played.add(current)
				current = next
				visited.add(current)
			}

			visited shouldHaveSize size
			visited shouldContainExactlyInAnyOrder (0 until size).toList()
		}
	}

	test("duplicate entries in playedIndices do not exhaust unplayed items") {
		val provider = ShuffleOrderIndexProvider()
		val result = provider.provideIndices(
			amount = 5,
			size = 3,
			playedIndices = listOf(0, 0, 0),
			currentIndex = 0,
		).toList()

		result shouldContainExactlyInAnyOrder listOf(1, 2)
	}

	test("provideIndices returns emptyList for non-positive size or amount and useNextIndex is safe when empty") {
		val provider = ShuffleOrderIndexProvider()
		provider.provideIndices(1, 0, emptyList(), Queue.INDEX_NONE).shouldBeEmpty()
		provider.provideIndices(0, 5, emptyList(), 0).shouldBeEmpty()
		provider.useNextIndex()
	}

	test("notifyRemoved removes target index and shifts higher cached indices") {
		val provider = ShuffleOrderIndexProvider()
		val initial = provider.provideIndices(3, 4, emptyList(), 0).toList()
		val removed = initial.first()

		provider.notifyRemoved(removed)

		val after = provider.provideIndices(3, 3, emptyList(), 0).toList()
		val expected = initial.drop(1).map { if (it > removed) it - 1 else it }
		after shouldContainExactly expected
	}
})
