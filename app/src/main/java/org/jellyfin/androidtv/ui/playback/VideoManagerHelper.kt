package org.jellyfin.androidtv.ui.playback

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import androidx.core.net.toUri
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.playback.media3.exoplayer.mapping.getFfmpegSubtitleMimeType
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.model.api.MediaStream
import timber.log.Timber
import java.util.UUID

/**
 * Codecs that are plain-text based. The server can convert these to SRT on the fly, which makes
 * it safe to serve them as an external (sidecar) subtitle stream. Bitmap based formats (PGS, DVD,
 * DVB) are excluded because the server can't convert them without OCR.
 */
private val textSubtitleCodecs = setOf(
	"srt",
	"subrip",
	"utf8",
	"text",
	"mov_text",
	"webvtt",
	"vtt",
	"microdvd",
	"subviewer",
)

/**
 * Whether this subtitle stream contains plain text that the server can expose as SRT.
 */
fun isTextSubtitleStream(stream: MediaStream): Boolean {
	val codec = stream.codec?.lowercase() ?: return false
	return codec in textSubtitleCodecs
}

/**
 * Build the URL of a server extracted (sidecar) subtitle for an embedded subtitle stream. The
 * server converts the stream to SRT on demand, which avoids parsing text tracks inside the
 * container on the client (the Media3 Matroska subtitle transcoder can crash mid playback).
 */
fun getSidecarSubtitleUrl(
	api: ApiClient,
	itemId: UUID,
	mediaSourceId: String,
	index: Int,
): String = api.subtitleApi.getSubtitleUrl(
	routeItemId = itemId,
	routeMediaSourceId = mediaSourceId,
	routeIndex = index,
	routeFormat = "srt",
)

fun getSidecarSubtitleMimeType(): String = getFfmpegSubtitleMimeType("srt", "application/x-subrip")

/**
 * Return the media type for the codec found in this media stream. First tries to infer the media type from the streams delivery URL and
 * falls back to the original stream codec.
 */
fun getSubtitleMediaStreamCodec(stream: MediaStream): String {
	val codec = requireNotNull(stream.codec)
	val codecMediaType = getFfmpegSubtitleMimeType(codec, "").ifBlank { null }

	val urlSubtitleExtension = stream.deliveryUrl?.toUri()?.lastPathSegment?.split('.')?.last()
	val urlExtensionMediaType = urlSubtitleExtension?.let { getFfmpegSubtitleMimeType(it, "") }?.ifBlank { null }

	return urlExtensionMediaType ?: codecMediaType ?: urlSubtitleExtension ?: codec
}

private var audioEffect: AudioEffect? = null

fun applyAudioNightmode(audioSessionId: Int) {
	Timber.i("Enabling audio night mode for session $audioSessionId")

	audioEffect?.release()

	audioEffect = when {
		// Use dynamics processinc on Android 9 (API 28) and newer
		AndroidVersion.isAtLeastP -> DynamicsProcessing(0, audioSessionId, null).apply {
			setLimiterAllChannelsTo(
				DynamicsProcessing.Limiter(
					true,
					true,
					1,
					30f,
					300f,
					10f,
					-24f,
					3f
				)
			)

			setPreEqAllChannelsTo(DynamicsProcessing.Eq(true, true, 5).apply {
				getBand(0).gain = 0f
				getBand(1).gain = 0.02f
				getBand(2).gain = 0.03f
				getBand(3).gain = 0.02f
				getBand(4).gain = 0f
			})

			enabled = true
		}

		// Use more simple equalizer implementation on older versions
		else -> Equalizer(0, audioSessionId).apply {
			setBandLevel(0, 0)
			setBandLevel(1, 2)
			setBandLevel(2, 3)
			setBandLevel(3, 2)
			setBandLevel(4, 0)
			enabled = true
		}
	}
}
