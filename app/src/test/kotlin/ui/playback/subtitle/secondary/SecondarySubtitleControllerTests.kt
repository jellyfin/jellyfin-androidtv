package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import androidx.media3.common.text.Cue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SecondarySubtitleRenderer.PrimaryMode
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.io.IOException
import java.util.UUID

private val firstItemId = UUID.fromString("00000000-0000-0000-0000-000000000001")
private val secondItemId = UUID.fromString("00000000-0000-0000-0000-000000000002")

private fun subtitleStream(
	index: Int,
	language: String? = "eng",
	isText: Boolean = true,
	codec: String = "srt",
	deliveryMethod: SubtitleDeliveryMethod = SubtitleDeliveryMethod.EXTERNAL,
): MediaStream = mockk {
	every { this@mockk.index } returns index
	every { type } returns MediaStreamType.SUBTITLE
	every { isTextSubtitleStream } returns isText
	every { supportsExternalStream } returns isText
	every { this@mockk.isForced } returns false
	every { this@mockk.language } returns language
	every { this@mockk.codec } returns codec
	every { this@mockk.deliveryMethod } returns deliveryMethod
}

private fun mediaSource(
	id: String = "source",
	streams: List<MediaStream> = listOf(subtitleStream(2, "eng"), subtitleStream(3, "fre"), subtitleStream(4, "ger")),
	defaultSubtitleIndex: Int? = null,
): MediaSourceInfo = mockk {
	every { this@mockk.id } returns id
	every { mediaStreams } returns streams
	every { defaultSubtitleStreamIndex } returns defaultSubtitleIndex
}

private class ControllerTestDisplay : SecondarySubtitleController.Display {
	override var primaryMode = PrimaryMode.NONE
	var shownTimeline: SubtitleCueTimeline<Cue>? = null

	override fun setTimeline(timeline: SubtitleCueTimeline<Cue>?) {
		shownTimeline = timeline
	}
}

private class ControllerTestNotifier : SecondarySubtitleController.Notifier {
	var failed = 0

	override fun onLoadFailed() {
		failed++
	}
}

// Downloads complete immediately, unless a pending download is set up for a track index
private class ControllerTestDownloader : SecondarySubtitleLoader.Downloader {
	val pending = mutableMapOf<Int, CompletableDeferred<String>>()
	val failing = mutableSetOf<Int>()

	override suspend fun download(itemId: UUID, mediaSourceId: String, index: Int): ByteArray {
		if (index in failing) throw IOException("Download failed")
		return (pending[index]?.await() ?: "srt").toByteArray()
	}
}

private class ControllerFixture {
	val downloader = ControllerTestDownloader()
	val display = ControllerTestDisplay()
	val notifier = ControllerTestNotifier()
	val videoQueueManager = VideoQueueManager()
	val controller = SecondarySubtitleController(
		loader = SecondarySubtitleLoader(downloader, { emptyList() }, Dispatchers.Unconfined),
		display = display,
		videoQueueManager = videoQueueManager,
		notifier = notifier,
		dispatcher = Dispatchers.Unconfined,
	)

	val savedLanguage get() = videoQueueManager.getLastPlayedSecondarySubtitleLanguageIsoCode()

	// Starts an item with primary track 2
	fun start(
		itemId: UUID = firstItemId,
		source: MediaSourceInfo = mediaSource(),
		isLiveTv: Boolean = false,
		primaryIndex: Int = 2,
	) {
		controller.bind(itemId, source, isLiveTv)
		controller.onPrimaryChanged(primaryIndex, PrimaryMode.CUES)
	}
}

class SecondarySubtitleControllerTests : FunSpec({
	test("select loads the track, shows it and saves its language") {
		val fixture = ControllerFixture().apply { start() }

		fixture.controller.select(3) shouldBe true

		fixture.controller.selectedIndex shouldBe 3
		fixture.display.shownTimeline.shouldNotBeNull()
		fixture.savedLanguage shouldBe "fre"
	}

	test("switching back to a track shows it again") {
		val fixture = ControllerFixture().apply { start() }

		fixture.controller.select(3)
		fixture.controller.select(4)
		fixture.controller.select(3)

		fixture.controller.selectedIndex shouldBe 3
		fixture.display.shownTimeline.shouldNotBeNull()
	}

	test("a failed load turns the secondary off with a toast and keeps the language") {
		val fixture = ControllerFixture().apply { start() }
		fixture.downloader.failing += 3

		fixture.controller.select(3)

		fixture.controller.selectedIndex shouldBe -1
		fixture.display.shownTimeline.shouldBeNull()
		fixture.notifier.failed shouldBe 1
		fixture.savedLanguage shouldBe "fre"
	}

	test("a newer pick replaces a load that hasn't finished") {
		val fixture = ControllerFixture().apply { start() }
		val slow = CompletableDeferred<String>()
		fixture.downloader.pending[3] = slow

		fixture.controller.select(3)
		fixture.controller.selectedIndex shouldBe 3
		fixture.display.shownTimeline.shouldBeNull()

		fixture.controller.select(4)
		slow.complete("srt")

		fixture.controller.selectedIndex shouldBe 4
		fixture.display.shownTimeline.shouldNotBeNull()
		fixture.notifier.failed shouldBe 0
	}

	test("select -1 turns the secondary off and saves that") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(3)

		fixture.controller.select(-1) shouldBe true

		fixture.controller.selectedIndex shouldBe -1
		fixture.display.shownTimeline.shouldBeNull()
		fixture.savedLanguage shouldBe ""
	}

	test("select refuses the primary and tracks that can't be a secondary") {
		val fixture = ControllerFixture().apply {
			start(source = mediaSource(streams = listOf(subtitleStream(2), subtitleStream(3, isText = false))))
		}

		fixture.controller.select(2) shouldBe false
		fixture.controller.select(3) shouldBe false
		fixture.controller.select(9) shouldBe false
		fixture.controller.selectedIndex shouldBe -1
	}

	test("not available during Live TV") {
		val fixture = ControllerFixture().apply { start(isLiveTv = true) }

		fixture.controller.isAvailable shouldBe false
		fixture.controller.select(3) shouldBe false
	}

	test("not available with fewer than two subtitle tracks") {
		val fixture = ControllerFixture().apply { start(source = mediaSource(streams = listOf(subtitleStream(2)))) }

		fixture.controller.isAvailable shouldBe false
	}

	test("not available while the primary is None") {
		val fixture = ControllerFixture().apply { start(primaryIndex = -1) }

		fixture.controller.isAvailable shouldBe false
		fixture.controller.select(3) shouldBe false
	}

	test("setting the primary to None clears the secondary") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(3)

		fixture.controller.onPrimaryChanged(-1, PrimaryMode.CUES)

		fixture.controller.selectedIndex shouldBe -1
		fixture.display.shownTimeline.shouldBeNull()
		fixture.display.primaryMode shouldBe PrimaryMode.NONE
	}

	test("changing the primary to another track keeps the secondary") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(3)

		fixture.controller.onPrimaryChanged(4, PrimaryMode.EXTERNAL)

		fixture.controller.selectedIndex shouldBe 3
		fixture.display.shownTimeline.shouldNotBeNull()
		fixture.display.primaryMode shouldBe PrimaryMode.EXTERNAL
	}

	test("picking the secondary as primary swaps the two") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(3)

		fixture.controller.onPrimaryChanged(3, PrimaryMode.CUES)

		fixture.controller.selectedIndex shouldBe 2
		fixture.display.shownTimeline.shouldNotBeNull()
		fixture.savedLanguage shouldBe "eng"
	}

	test("swapping turns the secondary off when the previous primary can't be a secondary") {
		val fixture = ControllerFixture().apply {
			start(source = mediaSource(streams = listOf(subtitleStream(2, isText = false), subtitleStream(3), subtitleStream(4))))
		}
		fixture.controller.select(3)

		fixture.controller.onPrimaryChanged(3, PrimaryMode.CUES)

		fixture.controller.selectedIndex shouldBe -1
		fixture.display.shownTimeline.shouldBeNull()
		fixture.savedLanguage shouldBe ""
	}

	test("a restart inside the same item keeps the secondary") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(3)

		fixture.start()

		fixture.controller.selectedIndex shouldBe 3
		fixture.display.shownTimeline.shouldNotBeNull()
	}

	test("a new item clears the secondary") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(3)

		fixture.controller.bind(secondItemId, mediaSource(), isLiveTv = false)

		fixture.controller.selectedIndex shouldBe -1
		fixture.display.shownTimeline.shouldBeNull()
		fixture.display.primaryMode shouldBe PrimaryMode.NONE
	}

	test("another media source of the same item clears the secondary") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(3)

		fixture.controller.bind(firstItemId, mediaSource(id = "other"), isLiveTv = false)

		fixture.controller.selectedIndex shouldBe -1
	}

	test("applySavedLanguage picks the saved language on a new item, preferring the server default") {
		val fixture = ControllerFixture()
		fixture.videoQueueManager.setLastPlayedSecondarySubtitleLanguageIsoCode("fre")
		val streams = listOf(subtitleStream(2, "eng"), subtitleStream(3, "fre"), subtitleStream(4, "fre"))
		fixture.start(source = mediaSource(streams = streams, defaultSubtitleIndex = 4))

		fixture.controller.applySavedLanguage()

		fixture.controller.selectedIndex shouldBe 4
		fixture.display.shownTimeline.shouldNotBeNull()
	}

	test("applySavedLanguage does nothing after the user turned the secondary off") {
		val fixture = ControllerFixture()
		fixture.videoQueueManager.setLastPlayedSecondarySubtitleLanguageIsoCode("")
		fixture.start()

		fixture.controller.applySavedLanguage()

		fixture.controller.selectedIndex shouldBe -1
	}

	test("applySavedLanguage only runs once per item") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.applySavedLanguage()
		fixture.videoQueueManager.setLastPlayedSecondarySubtitleLanguageIsoCode("fre")

		fixture.controller.applySavedLanguage()
		fixture.controller.selectedIndex shouldBe -1

		fixture.start(itemId = secondItemId)
		fixture.controller.applySavedLanguage()
		fixture.controller.selectedIndex shouldBe 3
	}

	test("applySavedLanguage keeps a secondary that's already picked") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(4)
		fixture.videoQueueManager.setLastPlayedSecondarySubtitleLanguageIsoCode("fre")

		fixture.controller.applySavedLanguage()

		fixture.controller.selectedIndex shouldBe 4
	}

	test("a failed automatic pick shows a toast") {
		val fixture = ControllerFixture()
		fixture.videoQueueManager.setLastPlayedSecondarySubtitleLanguageIsoCode("fre")
		fixture.downloader.failing += 3
		fixture.start()

		fixture.controller.applySavedLanguage()

		fixture.controller.selectedIndex shouldBe -1
		fixture.notifier.failed shouldBe 1
		fixture.savedLanguage shouldBe "fre"
	}

	test("release clears the secondary and refuses new picks") {
		val fixture = ControllerFixture().apply { start() }
		fixture.controller.select(3)

		fixture.controller.release()

		fixture.controller.selectedIndex shouldBe -1
		fixture.display.shownTimeline.shouldBeNull()
		fixture.display.primaryMode shouldBe PrimaryMode.NONE
		fixture.controller.isAvailable shouldBe false
		fixture.controller.select(3) shouldBe false
	}

	test("release cancels a load that hasn't finished") {
		val fixture = ControllerFixture().apply { start() }
		val slow = CompletableDeferred<String>()
		fixture.downloader.pending[3] = slow
		fixture.controller.select(3)

		fixture.controller.release()
		slow.complete("srt")

		fixture.display.shownTimeline.shouldBeNull()
		fixture.notifier.failed shouldBe 0
	}

	context("primaryMode") {
		test("None without a primary track") {
			SecondarySubtitleController.primaryMode(null, burningSubs = false, assDirectPlay = false) shouldBe PrimaryMode.NONE
		}

		test("Cues for a text track drawn by the player") {
			SecondarySubtitleController.primaryMode(subtitleStream(2), burningSubs = false, assDirectPlay = true) shouldBe
				PrimaryMode.CUES
		}

		test("External when burned in") {
			SecondarySubtitleController.primaryMode(subtitleStream(2), burningSubs = true, assDirectPlay = false) shouldBe
				PrimaryMode.EXTERNAL
		}

		test("External for ASS drawn by libass") {
			val stream = subtitleStream(2, codec = "ASS", deliveryMethod = SubtitleDeliveryMethod.EMBED)
			SecondarySubtitleController.primaryMode(stream, burningSubs = false, assDirectPlay = true) shouldBe PrimaryMode.EXTERNAL
		}

		test("Cues for ASS when libass is turned off") {
			val stream = subtitleStream(2, codec = "ass", deliveryMethod = SubtitleDeliveryMethod.EMBED)
			SecondarySubtitleController.primaryMode(stream, burningSubs = false, assDirectPlay = false) shouldBe PrimaryMode.CUES
		}

		test("Cues for ASS converted for HLS") {
			val stream = subtitleStream(2, codec = "ass", deliveryMethod = SubtitleDeliveryMethod.HLS)
			SecondarySubtitleController.primaryMode(stream, burningSubs = false, assDirectPlay = true) shouldBe PrimaryMode.CUES
		}
	}
})
