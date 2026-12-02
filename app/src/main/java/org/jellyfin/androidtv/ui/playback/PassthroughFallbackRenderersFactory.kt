package org.jellyfin.androidtv.ui.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import org.jellyfin.androidtv.util.profile.codec.getFallbackAudioCapabilities

@OptIn(UnstableApi::class)
class PassthroughFallbackRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
	override fun buildAudioSink(
		context: Context,
		enableFloatOutput: Boolean,
		enableAudioOutputPlaybackParams: Boolean,
	): AudioSink? {
		val capabilities = getFallbackAudioCapabilities(context)
			?: return super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams)

		// The audio capabilities are only used when the builder has no context
		@Suppress("DEPRECATION")
		return DefaultAudioSink.Builder()
			.setAudioCapabilities(capabilities)
			.setEnableFloatOutput(enableFloatOutput)
			.setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
			.build()
	}
}
