package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

class VideoManagerTrackOrdinalTests : FunSpec({
	fun stream(index: Int, type: MediaStreamType, external: Boolean = false): MediaStream = mockk {
		every { this@mockk.index } returns index
		every { this@mockk.type } returns type
		every { this@mockk.isExternal } returns external
	}

	val streams = listOf(
		stream(index = 0, type = MediaStreamType.VIDEO),
		stream(index = 1, type = MediaStreamType.AUDIO),
		stream(index = 2, type = MediaStreamType.AUDIO),
		stream(index = 3, type = MediaStreamType.SUBTITLE, external = true),
		stream(index = 4, type = MediaStreamType.SUBTITLE, external = false),
	)

	test("findStreamOrdinal maps internal streams by position within their type") {
		VideoManager.findStreamOrdinal(1, MediaStreamType.AUDIO, streams) shouldBe 0
		VideoManager.findStreamOrdinal(2, MediaStreamType.AUDIO, streams) shouldBe 1
		VideoManager.findStreamOrdinal(4, MediaStreamType.SUBTITLE, streams) shouldBe 0
	}

	test("findStreamOrdinal skips external streams and returns -1 for missing or invalid input") {
		VideoManager.findStreamOrdinal(3, MediaStreamType.SUBTITLE, streams) shouldBe -1
		VideoManager.findStreamOrdinal(99, MediaStreamType.AUDIO, streams) shouldBe -1
		VideoManager.findStreamOrdinal(1, null, streams) shouldBe -1
		VideoManager.findStreamOrdinal(1, MediaStreamType.AUDIO, null) shouldBe -1
	}

	test("findStreamIndexByOrdinal maps ordinals back to Jellyfin stream indices") {
		VideoManager.findStreamIndexByOrdinal(0, MediaStreamType.AUDIO, streams) shouldBe 1
		VideoManager.findStreamIndexByOrdinal(1, MediaStreamType.AUDIO, streams) shouldBe 2
		VideoManager.findStreamIndexByOrdinal(0, MediaStreamType.SUBTITLE, streams) shouldBe 4
	}

	test("findStreamIndexByOrdinal returns -1 for out-of-range or invalid input") {
		VideoManager.findStreamIndexByOrdinal(-1, MediaStreamType.AUDIO, streams) shouldBe -1
		VideoManager.findStreamIndexByOrdinal(2, MediaStreamType.AUDIO, streams) shouldBe -1
		VideoManager.findStreamIndexByOrdinal(0, null, streams) shouldBe -1
		VideoManager.findStreamIndexByOrdinal(0, MediaStreamType.AUDIO, null) shouldBe -1
	}
})
