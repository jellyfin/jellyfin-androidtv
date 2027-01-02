package org.jellyfin.playback.core.queue.order

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldBeUnique
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.shouldBe
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

class ShuffleOrderIndexProviderTests : FunSpec({
	test("provideIndices() only returns indices that are left to play") {
		for (size in 1..30) {
			for (amount in listOf(1, 15, 100)) {
				val provider = ShuffleOrderIndexProvider()
				val shuffled = (0 until size).shuffled()
				val currentIndex = shuffled.first()
				val playedIndices = shuffled.drop(1).take(size / 3)

				val indices = provider.provideIndices(amount, size, playedIndices, currentIndex)

				indices.size shouldBe min(amount, size - playedIndices.size - 1)
				indices.shouldBeUnique()
				indices shouldNotContain currentIndex
				indices.forEach { index ->
					index shouldBeInRange (0 until size)
					playedIndices shouldNotContain index
				}
			}
		}
	}

	test("provideIndices() returns the same indices until they are used") {
		val provider = ShuffleOrderIndexProvider()

		val next = provider.provideIndices(1, 50, emptyList(), 0)
		provider.provideIndices(1, 50, emptyList(), 0) shouldBe next

		val nextFifteen = provider.provideIndices(15, 50, emptyList(), 0)
		nextFifteen.take(1) shouldBe next
		provider.provideIndices(100, 50, emptyList(), 0).take(15) shouldBe nextFifteen
		provider.provideIndices(1, 50, emptyList(), 0) shouldBe next

		provider.useNextIndex()
		provider.provideIndices(14, 50, listOf(0), next.single()) shouldBe nextFifteen.drop(1)
	}

	test("provideIndices() returns every index exactly once when playing a complete queue") {
		for (size in listOf(1, 2, 3, 16, 200)) {
			val provider = ShuffleOrderIndexProvider()
			val playedIndices = mutableListOf<Int>()
			var currentIndex = 0

			while (true) {
				// The app peeks into the queue using different amounts while an entry is playing
				val peeked = provider.provideIndices(1, size, playedIndices, currentIndex)
				provider.provideIndices(100, size, playedIndices, currentIndex)
				provider.provideIndices(15, size, playedIndices, currentIndex)

				val nextIndex = provider.provideIndices(1, size, playedIndices, currentIndex).firstOrNull() ?: break
				listOf(nextIndex) shouldBe peeked
				provider.useNextIndex()

				playedIndices.add(currentIndex)
				currentIndex = nextIndex
			}

			(playedIndices + currentIndex) shouldContainExactlyInAnyOrder (0 until size).toList()
		}
	}

	test("provideIndices() drops indices that are not valid for the current queue") {
		val provider = ShuffleOrderIndexProvider()

		// Queue shrunk
		provider.provideIndices(100, 100, emptyList(), 0)
		provider.provideIndices(100, 5, emptyList(), 0) shouldContainExactlyInAnyOrder listOf(1, 2, 3, 4)

		// An upcoming index was played out of order
		provider.provideIndices(100, 5, listOf(0), 3) shouldContainExactlyInAnyOrder listOf(1, 2, 4)

		// Nothing left
		provider.provideIndices(100, 5, listOf(0, 3, 1, 2), 4).shouldBeEmpty()
		provider.provideIndices(100, 0, emptyList(), -1).shouldBeEmpty()
	}

	test("notifyRemoved() removes the index and moves the indices after it") {
		val provider = ShuffleOrderIndexProvider()
		val indices = provider.provideIndices(100, 10, emptyList(), 0)

		// The entry at index 4 is removed from the queue
		provider.notifyRemoved(4)

		provider.provideIndices(100, 9, emptyList(), 0) shouldBe indices.filter { it != 4 }.map { if (it > 4) it - 1 else it }
	}

	test("reset() forgets the calculated indices") {
		val provider = ShuffleOrderIndexProvider()
		provider.provideIndices(100, 100, emptyList(), 0)
		provider.reset()

		provider.provideIndices(100, 3, emptyList(), 0) shouldContainExactlyInAnyOrder listOf(1, 2)
	}

	test("useNextIndex() does nothing when there are no indices") {
		val provider = ShuffleOrderIndexProvider()
		provider.useNextIndex()

		provider.provideIndices(1, 1, emptyList(), 0).shouldBeEmpty()
	}

	test("can be used from multiple threads at the same time") {
		val size = 300
		val provider = ShuffleOrderIndexProvider()
		val playedIndices = CopyOnWriteArrayList<Int>()
		val currentIndex = AtomicInteger(0)
		val playing = AtomicBoolean(true)

		// Other threads peek into the queue while it is playing, like the user interface and the play session reporting do
		val executor = Executors.newFixedThreadPool(3)
		val peeking = List(3) {
			executor.submit {
				while (playing.get()) provider.provideIndices(listOf(1, 15, 100).random(), size, playedIndices, currentIndex.get())
			}
		}

		try {
			while (true) {
				val nextIndex = provider.provideIndices(1, size, playedIndices, currentIndex.get()).firstOrNull() ?: break
				provider.useNextIndex()

				playedIndices.add(currentIndex.get())
				currentIndex.set(nextIndex)
			}
		} finally {
			playing.set(false)
			executor.shutdown()
		}

		// Throws when peeking failed
		peeking.forEach { it.get() }
		(playedIndices + currentIndex.get()) shouldContainExactlyInAnyOrder (0 until size).toList()
	}
})
