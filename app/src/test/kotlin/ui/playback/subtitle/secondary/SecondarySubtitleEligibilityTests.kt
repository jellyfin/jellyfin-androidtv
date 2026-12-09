package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

private fun subtitleStream(
	index: Int,
	isText: Boolean = true,
	supportsExternal: Boolean = true,
	isForced: Boolean = false,
	language: String? = "eng",
): MediaStream = mockk {
	every { this@mockk.index } returns index
	every { type } returns MediaStreamType.SUBTITLE
	every { isTextSubtitleStream } returns isText
	every { supportsExternalStream } returns supportsExternal
	every { this@mockk.isForced } returns isForced
	every { this@mockk.language } returns language
}

// An audio or video track, which would otherwise pass every subtitle check
private fun nonSubtitleStream(index: Int, type: MediaStreamType): MediaStream = subtitleStream(index).also { stream ->
	every { stream.type } returns type
}

class SecondarySubtitleEligibilityTests : FunSpec({
	test("A text subtitle the server can serve externally is eligible") {
		SecondarySubtitleEligibility.isEligible(subtitleStream(2), primaryIndex = 3) shouldBe true
	}

	test("A track is eligible when no primary is selected") {
		SecondarySubtitleEligibility.isEligible(subtitleStream(2), primaryIndex = null) shouldBe true
	}

	test("The current primary track is not eligible") {
		SecondarySubtitleEligibility.isEligible(subtitleStream(2), primaryIndex = 2) shouldBe false
	}

	test("Image based subtitles are not eligible") {
		SecondarySubtitleEligibility.isEligible(subtitleStream(2, isText = false), primaryIndex = 3) shouldBe false
	}

	test("Subtitles the server cannot serve externally are not eligible") {
		SecondarySubtitleEligibility.isEligible(subtitleStream(2, supportsExternal = false), primaryIndex = 3) shouldBe false
	}

	test("Audio and video tracks are not eligible") {
		SecondarySubtitleEligibility.isEligible(nonSubtitleStream(0, MediaStreamType.VIDEO), primaryIndex = 3) shouldBe false
		SecondarySubtitleEligibility.isEligible(nonSubtitleStream(1, MediaStreamType.AUDIO), primaryIndex = 3) shouldBe false
	}

	test("eligibleStreams keeps eligible tracks in their original order") {
		val streams = listOf(
			nonSubtitleStream(0, MediaStreamType.VIDEO),
			nonSubtitleStream(1, MediaStreamType.AUDIO),
			subtitleStream(2),
			subtitleStream(3, isText = false),
			subtitleStream(4),
			subtitleStream(5),
		)

		SecondarySubtitleEligibility.eligibleStreams(streams, primaryIndex = 4).map { it.index } shouldContainExactly listOf(2, 5)
	}

	test("eligibleStreams returns an empty list when there are no streams") {
		SecondarySubtitleEligibility.eligibleStreams(null, primaryIndex = 2).shouldBeEmpty()
		SecondarySubtitleEligibility.eligibleStreams(emptyList(), primaryIndex = 2).shouldBeEmpty()
	}

	test("findByLanguage picks the first eligible track in the language") {
		val streams = listOf(
			subtitleStream(2, language = "jpn"),
			subtitleStream(3, language = "eng"),
			subtitleStream(4, language = "eng"),
		)

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = null)?.index shouldBe 3
	}

	test("findByLanguage ignores letter case in the language code") {
		val streams = listOf(subtitleStream(3, language = "ENG"))

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = null)?.index shouldBe 3
	}

	test("findByLanguage skips forced, ineligible and primary tracks") {
		val streams = listOf(
			subtitleStream(2, language = "eng"),
			subtitleStream(3, language = "eng", isForced = true),
			subtitleStream(4, language = "eng", isText = false),
			subtitleStream(5, language = "eng"),
		)

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = null)?.index shouldBe 5
	}

	test("findByLanguage prefers the server default track within the language") {
		val streams = listOf(
			subtitleStream(3, language = "eng"),
			subtitleStream(4, language = "eng"),
			subtitleStream(5, language = "eng"),
		)

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = 4)?.index shouldBe 4
	}

	test("findByLanguage takes the first match when the server default is in another language") {
		val streams = listOf(
			subtitleStream(3, language = "jpn"),
			subtitleStream(4, language = "eng"),
			subtitleStream(5, language = "eng"),
		)

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = 3)?.index shouldBe 4
	}

	test("findByLanguage takes the first match when the server default is the primary") {
		val streams = listOf(
			subtitleStream(2, language = "eng"),
			subtitleStream(3, language = "eng"),
			subtitleStream(4, language = "eng"),
		)

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = 2)?.index shouldBe 3
	}

	test("findByLanguage does not pick a forced or ineligible server default") {
		val streams = listOf(
			subtitleStream(3, language = "eng"),
			subtitleStream(4, language = "eng", isForced = true),
			subtitleStream(5, language = "eng", isText = false),
		)

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = 4)?.index shouldBe 3
		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = 5)?.index shouldBe 3
	}

	test("findByLanguage returns null when no track matches") {
		val streams = listOf(subtitleStream(3, language = "jpn"), subtitleStream(4, language = null))

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "eng", defaultIndex = null).shouldBeNull()
	}

	test("findByLanguage returns null when no language is saved") {
		val streams = listOf(subtitleStream(3, language = "eng"))

		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = null, defaultIndex = null).shouldBeNull()
		SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex = 2, language = "", defaultIndex = null).shouldBeNull()
	}
})
