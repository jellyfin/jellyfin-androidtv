package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.jellyfin.sdk.model.api.BaseItemDto

class VideoQueueManagerTests : FunSpec({
	test("a new queue clears the saved subtitle choice") {
		val manager = VideoQueueManager()
		manager.setLastPlayedSubtitleLanguageIsoCode("eng", forced = true)

		manager.setCurrentVideoQueue(listOf(mockk<BaseItemDto>()))

		manager.getLastPlayedSubtitleLanguageIsoCode() shouldBe null
		manager.isLastPlayedSubtitleForced() shouldBe false
	}

	test("moving within a queue keeps the choice") {
		val manager = VideoQueueManager()
		manager.setCurrentVideoQueue(listOf(mockk<BaseItemDto>(), mockk<BaseItemDto>()))
		manager.setLastPlayedSubtitleLanguageIsoCode("eng", forced = true)

		manager.setCurrentMediaPosition(1)

		manager.getLastPlayedSubtitleLanguageIsoCode() shouldBe "eng"
		manager.isLastPlayedSubtitleForced() shouldBe true
	}
})
