package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

/**
 * Decides which subtitle tracks can be shown as a secondary subtitle.
 *
 * A secondary subtitle is downloaded from the server as SRT, so a track is only eligible when the server reports that it is
 * text based and can be served on its own, outside the media file. Whether the secondary option is available at all (for
 * example during Live TV) is decided by the caller.
 */
object SecondarySubtitleEligibility {
	/**
	 * Returns true when [stream] can be shown as a secondary subtitle next to the primary track at [primaryIndex].
	 */
	fun isEligible(stream: MediaStream, primaryIndex: Int?): Boolean =
		stream.type == MediaStreamType.SUBTITLE &&
			stream.isTextSubtitleStream == true &&
			stream.supportsExternalStream == true &&
			stream.index != primaryIndex

	/**
	 * Returns the tracks in [streams] that can be shown as a secondary subtitle, in their original order.
	 */
	fun eligibleStreams(streams: List<MediaStream>?, primaryIndex: Int?): List<MediaStream> =
		streams.orEmpty().filter { isEligible(it, primaryIndex) }

	/**
	 * Picks the secondary subtitle for a new item from the eligible, non-forced tracks in [language]. Like the primary subtitle,
	 * it prefers the server's default subtitle track ([defaultIndex]) when that track is in the language, and otherwise takes
	 * the first match. Returns null when [language] is not set or no track matches.
	 */
	fun findByLanguage(streams: List<MediaStream>?, primaryIndex: Int?, language: String?, defaultIndex: Int?): MediaStream? {
		if (language.isNullOrBlank()) return null

		val matches = eligibleStreams(streams, primaryIndex).filter { stream ->
			stream.isForced != true && stream.language.equals(language, ignoreCase = true)
		}

		return matches.firstOrNull { it.index == defaultIndex } ?: matches.firstOrNull()
	}
}
