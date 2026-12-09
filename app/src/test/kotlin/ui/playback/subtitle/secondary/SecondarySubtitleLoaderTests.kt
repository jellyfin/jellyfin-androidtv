package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import java.util.UUID

private val itemId = UUID.fromString("00000000-0000-0000-0000-000000000001")
private const val MEDIA_SOURCE_ID = "source"

private fun cuesWithTiming(startMs: Long, durationMs: Long, cue: Cue = mockk()) =
	CuesWithTiming(listOf(cue), startMs * 1_000, durationMs * 1_000)

private class FakeDownloader(private val response: () -> String = { "srt" }) : SecondarySubtitleLoader.Downloader {
	val requests = mutableListOf<Triple<UUID, String, Int>>()

	override suspend fun download(itemId: UUID, mediaSourceId: String, index: Int): ByteArray {
		requests += Triple(itemId, mediaSourceId, index)
		return response().toByteArray(Charsets.UTF_8)
	}
}

private fun loader(
	downloader: SecondarySubtitleLoader.Downloader = FakeDownloader(),
	parser: SecondarySubtitleLoader.Parser = SecondarySubtitleLoader.Parser { listOf(cuesWithTiming(1_000, 1_000)) },
) = SecondarySubtitleLoader(downloader, parser, Dispatchers.Unconfined)

class SecondarySubtitleLoaderTests : FunSpec({
	test("toTimeline converts microseconds to milliseconds and keeps the cues") {
		val cue = mockk<Cue>()
		val timeline = SecondarySubtitleLoader.toTimeline(listOf(CuesWithTiming(listOf(cue), 1_500_000, 2_000_000)))

		timeline.cuesAt(1_499).shouldBeEmpty()
		timeline.cuesAt(1_500) shouldContainExactly listOf(cue)
		timeline.cuesAt(3_499) shouldContainExactly listOf(cue)
		timeline.cuesAt(3_500).shouldBeEmpty()
	}

	test("toTimeline drops cues without a duration") {
		val kept = mockk<Cue>()
		val timeline = SecondarySubtitleLoader.toTimeline(
			listOf(
				CuesWithTiming(listOf(mockk()), 0, C.TIME_UNSET),
				CuesWithTiming(listOf(kept), 1_000_000, 1_000_000),
			)
		)

		timeline.cuesAt(0).shouldBeEmpty()
		timeline.cuesAt(1_000) shouldContainExactly listOf(kept)
		timeline.nextBoundaryAfter(0) shouldBe 1_000
	}

	test("toTimeline drops cues without a start time") {
		val timeline = SecondarySubtitleLoader.toTimeline(listOf(CuesWithTiming(listOf(mockk()), C.TIME_UNSET, 1_000_000)))

		timeline.isEmpty shouldBe true
	}

	test("load downloads the track and parses the SRT text") {
		val cue = mockk<Cue>()
		val downloader = FakeDownloader { "1\n00:00:01,000 --> 00:00:02,000\nHello\n" }
		var parsed: String? = null
		val parser = SecondarySubtitleLoader.Parser { data ->
			parsed = data.toString(Charsets.UTF_8)
			listOf(cuesWithTiming(1_000, 1_000, cue))
		}

		val result = loader(downloader, parser).load(itemId, MEDIA_SOURCE_ID, 3)

		downloader.requests shouldContainExactly listOf(Triple(itemId, MEDIA_SOURCE_ID, 3))
		parsed shouldBe "1\n00:00:01,000 --> 00:00:02,000\nHello\n"
		result.getOrThrow().cuesAt(1_500) shouldContainExactly listOf(cue)
	}

	test("load keeps text outside ASCII intact") {
		val downloader = FakeDownloader { "日本語 – ñ" }
		var parsed: String? = null
		val parser = SecondarySubtitleLoader.Parser { data ->
			parsed = data.toString(Charsets.UTF_8)
			emptyList()
		}

		loader(downloader, parser).load(itemId, MEDIA_SOURCE_ID, 3)

		parsed shouldBe "日本語 – ñ"
	}

	test("load returns the cached timeline for the same track") {
		val downloader = FakeDownloader()
		val loader = loader(downloader)

		val first = loader.load(itemId, MEDIA_SOURCE_ID, 3).getOrThrow()
		val second = loader.load(itemId, MEDIA_SOURCE_ID, 3).getOrThrow()

		second shouldBeSameInstanceAs first
		downloader.requests.size shouldBe 1
	}

	test("load caches each media source and track separately") {
		val downloader = FakeDownloader()
		val loader = loader(downloader)

		loader.load(itemId, MEDIA_SOURCE_ID, 3)
		loader.load(itemId, MEDIA_SOURCE_ID, 4)
		loader.load(itemId, "other source", 3)

		downloader.requests.map { it.second to it.third } shouldContainExactly listOf(
			MEDIA_SOURCE_ID to 3,
			MEDIA_SOURCE_ID to 4,
			"other source" to 3,
		)
	}

	test("clear removes cached timelines") {
		val downloader = FakeDownloader()
		val loader = loader(downloader)

		loader.load(itemId, MEDIA_SOURCE_ID, 3)
		loader.clear()
		loader.load(itemId, MEDIA_SOURCE_ID, 3)

		downloader.requests.size shouldBe 2
	}

	test("load returns a failure when the download fails, and does not cache it") {
		val error = IllegalStateException("Server error")
		var fail = true
		val downloader = FakeDownloader { if (fail) throw error else "srt" }
		val loader = loader(downloader)

		val result = loader.load(itemId, MEDIA_SOURCE_ID, 3)
		result.exceptionOrNull() shouldBeSameInstanceAs error

		fail = false
		loader.load(itemId, MEDIA_SOURCE_ID, 3).isSuccess shouldBe true
		downloader.requests.size shouldBe 2
	}

	test("load returns a failure when parsing fails") {
		val error = IllegalArgumentException("Bad SRT")
		val parser = SecondarySubtitleLoader.Parser { throw error }

		loader(parser = parser).load(itemId, MEDIA_SOURCE_ID, 3).exceptionOrNull() shouldBeSameInstanceAs error
	}

	test("Cancelling a load throws instead of returning a failure, and caches nothing") {
		val started = CompletableDeferred<Unit>()
		var hang = true
		val downloader = FakeDownloader()
		val hangingDownloader = SecondarySubtitleLoader.Downloader { itemId, mediaSourceId, index ->
			if (hang) {
				started.complete(Unit)
				awaitCancellation()
			}
			downloader.download(itemId, mediaSourceId, index)
		}
		val loader = loader(hangingDownloader)

		coroutineScope {
			val load = async { loader.load(itemId, MEDIA_SOURCE_ID, 3) }
			started.await()
			load.cancel()
			shouldThrow<CancellationException> { load.await() }
		}

		hang = false
		loader.load(itemId, MEDIA_SOURCE_ID, 3).isSuccess shouldBe true
		downloader.requests.size shouldBe 1
	}

	test("An empty track loads as an empty timeline") {
		val result = loader(parser = { emptyList() }).load(itemId, MEDIA_SOURCE_ID, 3)

		result.getOrThrow().isEmpty shouldBe true
		result.exceptionOrNull().shouldBeNull()
	}

	test("The server downloader requests the SRT stream and returns the body without decoding it") {
		// Raw SRT, which the SDK's getSubtitle() fails to decode as JSON
		val srt = "1\n00:00:01,250 --> 00:00:03,750\nEspañol line 1\n".toByteArray(Charsets.UTF_8)
		val api = mockk<ApiClient>()
		coEvery { api.request(any(), any(), any(), any(), any()) } returns RawResponse(srt, 200, emptyMap())

		val data = SecondarySubtitleLoader.createDownloader(api).download(itemId, MEDIA_SOURCE_ID, 3)

		data shouldBe srt
		coVerify {
			api.request(
				HttpMethod.GET,
				"/Videos/{routeItemId}/{routeMediaSourceId}/Subtitles/{routeIndex}/Stream.{routeFormat}",
				mapOf(
					"routeItemId" to itemId,
					"routeMediaSourceId" to MEDIA_SOURCE_ID,
					"routeIndex" to 3,
					"routeFormat" to "srt",
				),
				emptyMap(),
				null,
			)
		}
	}
})
