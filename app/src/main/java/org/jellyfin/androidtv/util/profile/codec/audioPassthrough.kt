package org.jellyfin.androidtv.util.profile.codec

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioCapabilities
import timber.log.Timber

private val fallbackEncodings = intArrayOf(
	C.ENCODING_AC3,
	C.ENCODING_E_AC3,
	C.ENCODING_E_AC3_JOC,
	C.ENCODING_DTS,
	C.ENCODING_DTS_HD,
	C.ENCODING_DOLBY_TRUEHD,
)

// Some devices only report encoded formats as supported with a multichannel mask
private val fallbackChannelMasks = intArrayOf(
	AudioFormat.CHANNEL_OUT_7POINT1_SURROUND,
	AudioFormat.CHANNEL_OUT_5POINT1,
	AudioFormat.CHANNEL_OUT_STEREO,
)

private const val FALLBACK_SAMPLE_RATE = 48_000
private const val FALLBACK_MAX_CHANNEL_COUNT = 8

@OptIn(UnstableApi::class)
private val defaultAudioAttributes = AudioAttributes.Builder()
	.setUsage(C.USAGE_MEDIA)
	.setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
	.build()

/**
 * Media3 only uses [AudioManager.getDirectProfilesForAttributes] to detect passthrough support on API 33+ TV devices. Some devices
 * return an empty list there while [AudioManager.getDirectPlaybackSupport] does report encoded formats, causing all surround audio
 * to be decoded. For those devices this returns capabilities based on [AudioManager.getDirectPlaybackSupport], otherwise null.
 */
@OptIn(UnstableApi::class)
fun getFallbackAudioCapabilities(
	context: Context,
	attributes: AudioAttributes = defaultAudioAttributes,
): AudioCapabilities? {
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !Util.isTv(context)) return null

	val audioManager = context.getSystemService(AudioManager::class.java) ?: return null
	val platformAttributes = attributes.platformAudioAttributes
	if (audioManager.getDirectProfilesForAttributes(platformAttributes).isNotEmpty()) return null

	val hdmiDeviceTypes = setOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC)
	val routedDevices = audioManager.getAudioDevicesForAttributes(platformAttributes)
	if (routedDevices.none { it.type in hdmiDeviceTypes }) return null

	val encodings = fallbackEncodings.filter { encoding ->
		fallbackChannelMasks.any { channelMask ->
			val format = AudioFormat.Builder()
				.setEncoding(encoding)
				.setSampleRate(FALLBACK_SAMPLE_RATE)
				.setChannelMask(channelMask)
				.build()

			AudioManager.getDirectPlaybackSupport(format, platformAttributes) != AudioManager.DIRECT_PLAYBACK_NOT_SUPPORTED
		}
	}
	if (encodings.isEmpty()) return null

	Timber.d("No direct audio profiles available, using fallback passthrough encodings $encodings")

	@Suppress("DEPRECATION")
	return AudioCapabilities((encodings + C.ENCODING_PCM_16BIT).toIntArray(), FALLBACK_MAX_CHANNEL_COUNT)
}

@OptIn(UnstableApi::class)
fun isPassthroughAudioAvailable(context: Context, mimetype: String): Boolean {
	val attributes = defaultAudioAttributes

	val capabilities = getFallbackAudioCapabilities(context, attributes) ?: AudioCapabilities.getCapabilities(
		context,
		attributes,
		null,
		listOf(AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.CHANNEL_OUT_5POINT1)
	)

	val format = Format.Builder()
		.setSampleMimeType(mimetype)
		.setChannelCount(Integer.bitCount(AudioFormat.CHANNEL_OUT_STEREO))
		.setSampleRate(Format.NO_VALUE)
		.build()

	return capabilities.isPassthroughPlaybackSupported(format, attributes)
}
