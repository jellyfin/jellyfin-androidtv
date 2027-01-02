package org.jellyfin.androidtv.util.profile

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.jellyfin.androidtv.constant.Codec
import org.jellyfin.androidtv.preference.constant.BitstreamAudioFormat
import org.jellyfin.androidtv.preference.constant.BitstreamAudioMode
import org.jellyfin.sdk.model.api.CodecProfile
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.VideoRangeType

class DeviceProfileRangeTypeTests : FunSpec({
	beforeEach {
		mockkObject(KnownDefects)
		every { KnownDefects.hevcDoviHdr10PlusBug } returns false
		every { KnownDefects.unreportedDoviProfile7Support } returns false
	}

	afterEach {
		unmockkObject(KnownDefects)
	}

	fun createProfile(
		hevcDolbyVision: Boolean,
		forceEnabledHdr: Set<VideoRangeType> = emptySet(),
		forceDisabledHdr: Set<VideoRangeType> = emptySet(),
		dtsMode: BitstreamAudioMode = BitstreamAudioMode.DISABLE,
		dtsChannelCounts: List<Int> = emptyList(),
	): DeviceProfile {
		val mediaTest = mockk<MediaCodecCapabilitiesTest>(relaxed = true) {
			every { supportsHevc() } returns true
			every { supportsHevcMain10() } returns true
			every { supportsHevcHDR10() } returns true
			every { supportsHevcHDR10Plus() } returns true
			every { supportsHevcDolbyVision() } returns hevcDolbyVision
			every { supportsHevcDolbyVisionEL() } returns false
			every { supportsAV1() } returns false
		}

		return createDeviceProfile(
			mediaTest = mediaTest,
			maxBitrate = 100_000_000,
			bitstreamAudioModes = mapOf(
				BitstreamAudioFormat.AC3 to BitstreamAudioMode.ENABLE,
				BitstreamAudioFormat.EAC3 to BitstreamAudioMode.ENABLE,
				BitstreamAudioFormat.DTS to dtsMode,
				BitstreamAudioFormat.TRUEHD to BitstreamAudioMode.DISABLE,
			),
			getPassthroughChannelCounts = { format ->
				check(format == BitstreamAudioFormat.DTS)
				dtsChannelCounts
			},
			downMixAudio = false,
			assDirectPlay = false,
			pgsDirectPlay = false,
			userAVCLevel = null,
			userHEVCLevel = null,
			forceEnabledHdr = forceEnabledHdr,
			forceDisabledHdr = forceDisabledHdr,
		)
	}

	fun DeviceProfile.rangeTypeProfiles(codec: String, container: String?): List<CodecProfile> = codecProfiles.filter { profile ->
		profile.type == CodecType.VIDEO &&
			profile.codec == codec &&
			profile.container == container &&
			profile.conditions.any { it.property == ProfileConditionValue.VIDEO_RANGE_TYPE }
	}

	fun CodecProfile.rangeTypes(): List<String> {
		val condition = conditions.single { it.property == ProfileConditionValue.VIDEO_RANGE_TYPE }
		condition.condition shouldBe ProfileConditionType.EQUALS_ANY
		return condition.value!!.split('|')
	}

	test("DTS passthrough declares the detected channel counts for audio and video") {
		val dtsCodecs = "${Codec.Audio.DTS},${Codec.Audio.DCA}"
		val profile = createProfile(
			hevcDolbyVision = false,
			dtsMode = BitstreamAudioMode.AUTO,
			dtsChannelCounts = listOf(2, 6),
		)
		val dtsProfiles = profile.codecProfiles.filter { it.codec == dtsCodecs }

		dtsProfiles.map { it.type } shouldBe listOf(CodecType.AUDIO, CodecType.VIDEO_AUDIO)
		for (dtsProfile in dtsProfiles) {
			val channelConditions = dtsProfile.conditions.filter { it.property == ProfileConditionValue.AUDIO_CHANNELS }
			channelConditions.associate { it.condition to it.value } shouldBe mapOf(
				ProfileConditionType.EQUALS_ANY to "2|6",
				ProfileConditionType.LESS_THAN_EQUAL to "6",
			)
		}
	}

	test("HEVC profile declares supported range types including Dolby Vision") {
		val profile = createProfile(hevcDolbyVision = true)

		val hevc = profile.rangeTypeProfiles(Codec.Video.HEVC, container = null)
		hevc shouldHaveSize 1
		hevc.single().applyConditions.shouldBeEmpty()

		val rangeTypes = hevc.single().rangeTypes()
		rangeTypes shouldContainAll listOf(
			VideoRangeType.SDR.serialName,
			VideoRangeType.HDR10.serialName,
			VideoRangeType.HDR10_PLUS.serialName,
			VideoRangeType.DOVI.serialName,
			VideoRangeType.DOVI_WITH_HDR10.serialName,
		)
		rangeTypes shouldNotContain VideoRangeType.DOVI_INVALID.serialName
		rangeTypes shouldNotContain VideoRangeType.DOVI_WITH_EL.serialName
		rangeTypes shouldNotContain VideoRangeType.UNKNOWN.serialName
	}

	test("HEVC MPEG-TS profile excludes Dolby Vision when the device supports it") {
		val profile = createProfile(hevcDolbyVision = true)

		val hevcTs = profile.rangeTypeProfiles(Codec.Video.HEVC, container = Codec.Container.TS)
		hevcTs shouldHaveSize 1

		val rangeTypes = hevcTs.single().rangeTypes()
		rangeTypes shouldContain VideoRangeType.HDR10.serialName
		rangeTypes shouldContain VideoRangeType.HDR10_PLUS.serialName
		rangeTypes.filter { it.startsWith("DOVI") }.shouldBeEmpty()
	}

	test("HEVC range types exclude Dolby Vision without device support") {
		val profile = createProfile(hevcDolbyVision = false)

		val rangeTypes = profile.rangeTypeProfiles(Codec.Video.HEVC, container = null).single().rangeTypes()
		rangeTypes shouldNotContain VideoRangeType.DOVI.serialName
		// Profile 8.1 can still be played as HDR10
		rangeTypes shouldContain VideoRangeType.DOVI_WITH_HDR10.serialName

		// The fallback layer plays the same in MPEG-TS, so no container specific profile is needed
		profile.rangeTypeProfiles(Codec.Video.HEVC, container = Codec.Container.TS).shouldBeEmpty()
	}

	test("HDR overrides are reflected in the declared range types") {
		val profile = createProfile(
			hevcDolbyVision = false,
			forceEnabledHdr = setOf(VideoRangeType.DOVI),
			forceDisabledHdr = setOf(VideoRangeType.HDR10_PLUS),
		)

		val rangeTypes = profile.rangeTypeProfiles(Codec.Video.HEVC, container = null).single().rangeTypes()
		rangeTypes shouldContain VideoRangeType.DOVI.serialName
		rangeTypes shouldNotContain VideoRangeType.HDR10_PLUS.serialName
	}
})
