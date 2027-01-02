package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.constant.Codec
import org.jellyfin.androidtv.data.compat.VideoOptions
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.deviceprofile.buildDeviceProfile

class VideoOptionsTests : FunSpec({
	fun audio(id: Int, format: String, count: Int?) = mockk<MediaStream> {
		every { index } returns id
		every { type } returns MediaStreamType.AUDIO
		every { codec } returns format
		every { channels } returns count
	}

	fun options(vararg tracks: MediaStream, defaultIndex: Int? = null, eac3: Boolean = true) = VideoOptions().apply {
		transcodeMultichannelAac = true
		mediaSourceId = "movie"
		mediaSources = listOf(mockk<MediaSourceInfo> {
			every { id } returns "movie"
			every { mediaStreams } returns tracks.toList()
			every { defaultAudioStreamIndex } returns defaultIndex
		})
		profile = buildDeviceProfile {
			transcodingProfile {
				type = DlnaProfileType.VIDEO
				container = Codec.Container.TS
				if (eac3) audioCodec(Codec.Audio.AAC, Codec.Audio.AC3, Codec.Audio.EAC3)
				else audioCodec(Codec.Audio.AAC, Codec.Audio.AC3)
			}
			transcodingProfile {
				type = DlnaProfileType.AUDIO
				container = Codec.Container.TS
				audioCodec(Codec.Audio.AAC)
			}
		}
	}

	test("multichannel AAC requests only E-AC-3 for video and allows video copy") {
		val request = options(audio(3, "aac", 6)).toPlaybackInfo(0)
		request.enableDirectPlay shouldBe false
		request.allowVideoStreamCopy shouldBe true
		request.allowAudioStreamCopy shouldBe false
		request.audioStreamIndex shouldBe 3
		request.deviceProfile!!.transcodingProfiles.map { it.audioCodec } shouldBe listOf("eac3", "aac")
	}

	test("switching audio tracks uses stream indices and restores the original profile for E-AC-3") {
		val video = options(audio(2, "eac3", 6), audio(5, "AAC", 6), defaultIndex = 2)
		video.toPlaybackInfo(0).deviceProfile shouldBe video.profile
		video.audioStreamIndex = 5
		video.toPlaybackInfo(0).allowAudioStreamCopy shouldBe false
		video.audioStreamIndex = 2
		val request = video.toPlaybackInfo(0)
		request.allowAudioStreamCopy shouldBe true
		request.enableDirectPlay shouldBe true
		request.deviceProfile shouldBe video.profile
	}

	test("preserve normal negotiation for stereo, unknown channels and ambiguous selections") {
		for (video in listOf(
			options(audio(1, "aac", 2)),
			options(audio(1, "aac", null)),
			options(audio(1, "aac", 6), audio(2, "eac3", 6)),
		)) {
			video.toPlaybackInfo(0).enableDirectPlay shouldBe true
		}
	}

	test("respect the user setting and the device profile") {
		val aac = audio(1, "aac", 6)
		val video = options(aac)
		video.transcodeMultichannelAac = false
		video.toPlaybackInfo(0).allowAudioStreamCopy shouldBe true
		options(aac, eac3 = false).toPlaybackInfo(0).allowAudioStreamCopy shouldBe true
	}
})
