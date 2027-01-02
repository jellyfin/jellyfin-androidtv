package org.jellyfin.androidtv.util.profile.codec

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities

@OptIn(UnstableApi::class)
class AudioPassthroughCapabilities(context: Context) {
	private val attributes = AudioAttributes.Builder()
		.setUsage(C.USAGE_MEDIA)
		.setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
		.build()

	private val capabilities by lazy {
		AudioCapabilities.getCapabilities(
			context,
			attributes,
			null,
			emptyList()
		)
	}

	fun getSupportedChannelCounts(
		mimetype: String,
		minChannelCount: Int = 1,
		maxChannelCount: Int = 8,
	): List<Int> = (minChannelCount..maxChannelCount)
		.filter { isPassthroughAudioAvailable(mimetype, it) }

	private fun isPassthroughAudioAvailable(mimetype: String, channelCount: Int): Boolean {
		val format = Format.Builder()
			.setSampleMimeType(mimetype)
			.setChannelCount(channelCount)
			.setSampleRate(Format.NO_VALUE)
			.build()

		return capabilities.isPassthroughPlaybackSupported(format, attributes)
	}
}
