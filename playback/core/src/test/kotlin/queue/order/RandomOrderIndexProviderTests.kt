package org.jellyfin.playback.core.queue.order

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeInRange
import org.jellyfin.playback.core.queue.Queue

class RandomOrderIndexProviderTests : FunSpec({
	test("provideIndices returns emptyList when size or amount is non-positive") {
		val provider = RandomOrderIndexProvider()
		provider.provideIndices(1, 0, emptyList(), Queue.INDEX_NONE).shouldBeEmpty()
		provider.provideIndices(1, -1, emptyList(), Queue.INDEX_NONE).shouldBeEmpty()
		provider.provideIndices(0, 5, emptyList(), 0).shouldBeEmpty()
		provider.useNextIndex()
	}

	test("provideIndices caches generated indices and drops stale out-of-bounds entries when size shrinks") {
		val provider = RandomOrderIndexProvider()
		val first = provider.provideIndices(5, 10, emptyList(), 0).toList()
		val second = provider.provideIndices(5, 10, emptyList(), 0).toList()
		second shouldContainExactly first

		val afterShrink = provider.provideIndices(5, 2, emptyList(), 0).toList()
		afterShrink shouldHaveSize 5
		afterShrink.forEach { it shouldBeInRange (0 until 2) }
	}
})
