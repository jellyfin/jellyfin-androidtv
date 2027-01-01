package org.jellyfin.androidtv.data.compat

import org.jellyfin.androidtv.constant.Codec
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

class VideoOptions : AudioOptions() {
	var audioStreamIndex: Int? = null
	var subtitleStreamIndex: Int? = null
	var alwaysBurnInSubtitleWhenTranscoding: Boolean = false
	var transcodeMultichannelAac = false

	fun audioStreamToTranscode(index: Int?): MediaStream? {
		if (!transcodeMultichannelAac) return null

		val source = mediaSources?.singleOrNull { mediaSourceId == null || it.id == mediaSourceId } ?: return null
		val selected = index?.takeIf { it >= 0 } ?: source.defaultAudioStreamIndex
		val audio = source.mediaStreams?.singleOrNull {
			it.type == MediaStreamType.AUDIO && (selected == null || it.index == selected)
		} ?: return null

		if ((audio.channels ?: 0) <= 2 || !audio.codec.equals(Codec.Audio.AAC, ignoreCase = true)) return null
		val supportsEac3 = profile?.transcodingProfiles.orEmpty().any {
			it.type == DlnaProfileType.VIDEO && Codec.Audio.EAC3 in it.audioCodec?.split(',').orEmpty()
		}
		return audio.takeIf { supportsEac3 }
	}
}
