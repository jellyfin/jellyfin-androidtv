package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.subrip.SubripParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpMethod
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * Loads a subtitle track from the server as SRT and turns it into a [SubtitleCueTimeline].
 *
 * Downloading and parsing run on [dispatcher], off the main thread. Loaded timelines are cached by media source and track
 * index until [clear] is called, which should happen when playback ends.
 */
class SecondarySubtitleLoader(
	private val downloader: Downloader,
	private val parser: Parser,
	private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
	/**
	 * Downloads a subtitle track as SRT data.
	 */
	fun interface Downloader {
		suspend fun download(itemId: UUID, mediaSourceId: String, index: Int): ByteArray
	}

	/**
	 * Parses SRT data into cues with their timing.
	 */
	fun interface Parser {
		fun parse(data: ByteArray): List<CuesWithTiming>
	}

	private data class CacheKey(val mediaSourceId: String, val index: Int)

	private val cache = ConcurrentHashMap<CacheKey, SubtitleCueTimeline<Cue>>()

	/**
	 * Loads subtitle track [index] of media source [mediaSourceId] of item [itemId]. Returns a failure when downloading or parsing
	 * fails. Cancelling the calling coroutine cancels the load, and nothing is cached.
	 */
	suspend fun load(itemId: UUID, mediaSourceId: String, index: Int): Result<SubtitleCueTimeline<Cue>> {
		val key = CacheKey(mediaSourceId, index)
		cache[key]?.let { return Result.success(it) }

		val result = runCatching {
			withContext(dispatcher) {
				val srt = downloader.download(itemId, mediaSourceId, index)
				toTimeline(parser.parse(srt))
			}
		}

		result.onFailure { error ->
			// Let cancellation reach the caller instead of reporting it as a failed load
			if (error is CancellationException) throw error
			Timber.w(error, "Failed to load secondary subtitle $index of media source $mediaSourceId")
		}
		result.onSuccess { timeline -> cache[key] = timeline }

		return result
	}

	/**
	 * Removes all cached timelines.
	 */
	fun clear() = cache.clear()

	companion object {
		private const val MICROS_PER_MILLI = 1_000

		/**
		 * Creates a loader that downloads through the Jellyfin [api] and parses with Media3's [SubripParser].
		 */
		fun create(api: ApiClient) = SecondarySubtitleLoader(
			downloader = createDownloader(api),
			parser = { data ->
				buildList {
					SubripParser().parse(data, 0, data.size, SubtitleParser.OutputOptions.allCues()) { add(it) }
				}
			},
		)

		/**
		 * Creates a downloader for the subtitle stream endpoint of the Jellyfin [api].
		 *
		 * The SDK's `subtitleApi.getSubtitle()` can't be used: it declares the response as a String and decodes the body as JSON,
		 * which fails on SRT. This makes the same request and returns the body as it is.
		 */
		internal fun createDownloader(api: ApiClient) = Downloader { itemId, mediaSourceId, index ->
			api.request(
				HttpMethod.GET,
				SUBTITLE_STREAM_PATH,
				mapOf(
					"routeItemId" to itemId,
					"routeMediaSourceId" to mediaSourceId,
					"routeIndex" to index,
					"routeFormat" to "srt",
				),
				emptyMap(),
				null,
			).body
		}

		private const val SUBTITLE_STREAM_PATH = "/Videos/{routeItemId}/{routeMediaSourceId}/Subtitles/{routeIndex}/Stream.{routeFormat}"

		/**
		 * Converts parsed cues to a timeline. Cues without a known start time or duration are dropped.
		 */
		internal fun toTimeline(cuesWithTiming: List<CuesWithTiming>): SubtitleCueTimeline<Cue> = SubtitleCueTimeline(
			cuesWithTiming
				.filter { it.startTimeUs != C.TIME_UNSET && it.durationUs != C.TIME_UNSET }
				.map { cues ->
					SubtitleCueTimeline.Entry(
						startMs = cues.startTimeUs / MICROS_PER_MILLI,
						endMs = (cues.startTimeUs + cues.durationUs) / MICROS_PER_MILLI,
						cues = cues.cues,
					)
				}
		)
	}
}
