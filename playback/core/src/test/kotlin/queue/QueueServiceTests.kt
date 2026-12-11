package org.jellyfin.playback.core.queue

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.jellyfin.playback.core.NoOpPlayerVolumeState
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlaybackManagerOptions
import org.jellyfin.playback.core.backend.BasePlayerBackend
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStream
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.queue.supplier.QueueSupplier
import org.jellyfin.playback.core.support.PlaySupportReport
import org.jellyfin.playback.core.timedevent.TimedEvent
import org.jellyfin.playback.core.ui.PlayerSubtitleView
import org.jellyfin.playback.core.ui.PlayerSurfaceView
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private fun testEntry(name: String): QueueEntry = QueueEntry().apply {
	metadata = QueueEntryMetadata(mediaId = name, title = name)
}

private class ListQueueSupplier(private val items: List<QueueEntry>) : QueueSupplier {
	override val size: Int get() = items.size
	override suspend fun getItem(index: Int): QueueEntry? = items.getOrNull(index)
}

private class FakePlayerBackend : BasePlayerBackend() {
	override fun supportsStream(stream: MediaStream): PlaySupportReport = mockk(relaxed = true)
	override fun setSurfaceView(surfaceView: PlayerSurfaceView?) = Unit
	override fun setSubtitleView(surfaceView: PlayerSubtitleView?) = Unit
	override fun prepareItem(item: QueueEntry) = Unit
	override fun playItem(item: QueueEntry) = Unit
	override fun play() = Unit
	override fun pause() = Unit
	override fun stop() = Unit
	override fun seekTo(position: Duration) = Unit
	override fun setScrubbing(scrubbing: Boolean) = Unit
	override fun setSpeed(speed: Float) = Unit
	override fun getPositionInfo(): PositionInfo = PositionInfo.EMPTY
	override fun setTimedEvents(timedEvents: List<TimedEvent>) = Unit

	fun emitMediaStreamEnd(stream: PlayableMediaStream) {
		listener?.onMediaStreamEnd(stream, Duration.ZERO)
	}
}

private fun testStream(entry: QueueEntry) = PlayableMediaStream(
	identifier = "id-${entry.metadata.mediaId}",
	conversionMethod = MediaConversionMethod.None,
	container = MediaStreamContainer("mp3"),
	tracks = emptyList(),
	queueEntry = entry,
	url = "https://example.com/${entry.metadata.mediaId}",
)

private fun createPlaybackManager(backend: FakePlayerBackend = FakePlayerBackend()): PlaybackManager {
	val options = PlaybackManagerOptions(
		playerVolumeState = NoOpPlayerVolumeState(),
		defaultRewindAmount = { 10.seconds },
		defaultFastForwardAmount = { 10.seconds },
	)
	return PlaybackManager(backend, mutableListOf(QueueService()), options)
}

private suspend fun PlaybackManager.addSupplierAndWaitReady(items: List<QueueEntry>) {
	queue.addSupplier(ListQueueSupplier(items))
	withTimeout(2.seconds) {
		queue.entry.first { it === items.first() }
	}
}

class QueueServiceTests : FunSpec({
	test("clear resets removedEntries so subsequent queue estimatedSize and next work") {
		val manager = createPlaybackManager()
		val a1 = testEntry("A1")
		val a2 = testEntry("A2")
		manager.addSupplierAndWaitReady(listOf(a1, a2))
		manager.queue.peekNext(2)
		manager.queue.removeEntry(a1)
		manager.queue.removeEntry(a2)

		manager.queue.clear()

		val b1 = testEntry("B1")
		val b2 = testEntry("B2")
		manager.addSupplierAndWaitReady(listOf(b1, b2))

		manager.queue.estimatedSize shouldBe 2
		manager.queue.next() shouldBe b2
	}

	test("clear resets orderIndexProvider so cached indices from previous queue do not leak") {
		val manager = createPlaybackManager()
		manager.state.setPlaybackOrder(PlaybackOrder.RANDOM)
		delay(100)

		val largeQueue = (0 until 100).map { testEntry("Large$it") }
		manager.addSupplierAndWaitReady(largeQueue)
		manager.queue.peekNext(5)

		manager.queue.clear()

		val singleItem = testEntry("Only")
		manager.addSupplierAndWaitReady(listOf(singleItem))

		val peeked = manager.queue.peekNext(5)
		peeked shouldHaveSize 5
		peeked.forEach { it shouldBe singleItem }
	}

	test("removeEntry clears entry and entryIndex when removing the only active item") {
		val manager = createPlaybackManager()
		val only = testEntry("Only")
		manager.addSupplierAndWaitReady(listOf(only))

		manager.queue.removeEntry(only)

		manager.queue.entries.value.shouldBeEmpty()
		manager.queue.entry.value.shouldBeNull()
		manager.queue.entryIndex.value shouldBe Queue.INDEX_NONE
	}

	test("removeEntry clears entry and entryIndex when removing the last active item") {
		val manager = createPlaybackManager()
		val first = testEntry("First")
		val last = testEntry("Last")
		manager.addSupplierAndWaitReady(listOf(first, last))
		manager.queue.setIndex(1)

		manager.queue.removeEntry(last)

		manager.queue.entries.value shouldContainExactly listOf(first)
		manager.queue.entry.value.shouldBeNull()
		manager.queue.entryIndex.value shouldBe Queue.INDEX_NONE
	}

	test("removeEntry advances to next item without duplicating previous item in history") {
		val manager = createPlaybackManager()
		val a = testEntry("A")
		val b = testEntry("B")
		val c = testEntry("C")
		manager.addSupplierAndWaitReady(listOf(a, b, c))
		manager.queue.next() // now at B, history = [0]
		manager.queue.peekNext(1) // fetch C

		manager.queue.removeEntry(b)

		manager.queue.entry.value shouldBe c
		manager.queue.entryIndex.value shouldBe 1
		// Pressing previous once goes back to A; pressing again has no stale duplicate
		manager.queue.previous() shouldBe a
		manager.queue.previous().shouldBeNull()
	}

	test("removeEntry shifts entryIndex when removing an earlier non-active item") {
		val manager = createPlaybackManager()
		val a = testEntry("A")
		val b = testEntry("B")
		val c = testEntry("C")
		manager.addSupplierAndWaitReady(listOf(a, b, c))
		manager.queue.setIndex(2)

		manager.queue.removeEntry(a)

		manager.queue.entry.value shouldBe c
		manager.queue.entryIndex.value shouldBe 1
	}

	test("stale MediaStreamEnded for an earlier entry does not advance the newly active entry") {
		val backend = FakePlayerBackend()
		val manager = createPlaybackManager(backend)
		val a = testEntry("A")
		val b = testEntry("B")
		val c = testEntry("C")
		manager.addSupplierAndWaitReady(listOf(a, b, c))
		delay(50)

		manager.queue.setIndex(1)
		manager.queue.entry.value shouldBe b

		backend.emitMediaStreamEnd(testStream(a))
		delay(100)

		manager.queue.entry.value shouldBe b
		manager.queue.entryIndex.value shouldBe 1
	}

	test("MediaStreamEnded for the currently active entry advances to the next item") {
		val backend = FakePlayerBackend()
		val manager = createPlaybackManager(backend)
		val a = testEntry("A")
		val b = testEntry("B")
		manager.addSupplierAndWaitReady(listOf(a, b))
		delay(50)

		backend.emitMediaStreamEnd(testStream(a))
		withTimeout(2.seconds) {
			manager.queue.entry.first { it === b }
		}

		manager.queue.entry.value shouldBe b
		manager.queue.entryIndex.value shouldBe 1
	}

	test("repeat mode does not consume REPEAT_ENTRY_ONCE or return INDEX_NONE on an empty queue") {
		val manager = createPlaybackManager()
		manager.state.setRepeatMode(RepeatMode.REPEAT_ENTRY_ONCE)

		manager.queue.peekNext(useRepeatMode = true).shouldBeNull()
		manager.queue.next(useRepeatMode = true).shouldBeNull()
		manager.state.repeatMode.value shouldBe RepeatMode.REPEAT_ENTRY_ONCE

		manager.state.setRepeatMode(RepeatMode.REPEAT_ENTRY_INFINITE)
		manager.queue.peekNext(useRepeatMode = true).shouldBeNull()
		manager.queue.next(useRepeatMode = true).shouldBeNull()
	}
})
