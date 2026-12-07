package org.jellyfin.androidtv.ui.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.koin.android.ext.android.inject
import timber.log.Timber

@OptIn(UnstableApi::class)
fun PlaybackController.disableDefaultSubtitles() {
	Timber.i("Disabling non-baked subtitles")

	with(mVideoManager.mExoPlayer.trackSelector!!) {
		parameters = parameters.buildUpon()
			.clearOverridesOfType(C.TRACK_TYPE_TEXT)
			.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
			.build()
	}
}

fun PlaybackController.selectSubtitleIndex(index: Int) {
	if (!hasFragment()) return

	// Save subtitle language preference for restoration after NextUp screen
	val videoQueueManager by fragment.inject<VideoQueueManager>()
	if (index == -1) {
		// Use empty string to indicate "subtitles explicitly disabled" vs null meaning "no preference"
		videoQueueManager.setLastPlayedSubtitleLanguageIsoCode("")
	} else {
		val stream = currentMediaSource.mediaStreams?.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == index }
		videoQueueManager.setLastPlayedSubtitleLanguageIsoCode(stream?.language)
	}

	setSubtitleIndex(index)
}

@JvmOverloads
fun PlaybackController.setSubtitleIndex(index: Int, force: Boolean = false) {
	Timber.i("Switching subtitles from index ${mCurrentOptions.subtitleStreamIndex} to $index")

	// Already using this subtitle index
	if (mCurrentOptions.subtitleStreamIndex == index && !force) return

	when {
		index == -1 -> disableSubtitles()

		burningSubs -> {
			Timber.i("Restarting playback to disable subtitle baking")

			// If we're currently burning subs and want to switch streams we need some special behavior
			// to stop the current baked subs. We can just stop & start with the new subtitle index for that
			restartWithSubtitleIndex(index, burnSubtitles = false)
		}

		else -> enableSubtitleStream(index)
	}
}

private fun PlaybackController.disableSubtitles() {
	mCurrentOptions.subtitleStreamIndex = -1

	if (burningSubs) {
		Timber.i("Disabling subtitle baking")
		restartWithSubtitleIndex(-1, burnSubtitles = false)
	} else {
		disableDefaultSubtitles()
	}
}

private fun PlaybackController.restartWithSubtitleIndex(index: Int, burnSubtitles: Boolean) {
	stop()
	burningSubs = burnSubtitles
	mCurrentOptions.subtitleStreamIndex = index
	play(mCurrentPosition, index)
}

private fun PlaybackController.enableSubtitleStream(index: Int) {
	val mediaSource = currentMediaSource
	val stream = mediaSource.mediaStreams?.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == index }
	if (stream == null) {
		Timber.w("Failed to find correct media stream")
		return setSubtitleIndex(-1)
	}

	when {
		stream.deliveryMethod == SubtitleDeliveryMethod.ENCODE || shouldBurnInSubtitles(currentStreamInfo.playMethod) -> {
			Timber.i("Restarting playback for subtitle baking")
			restartWithSubtitleIndex(index, burnSubtitles = true)
		}

		stream.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL ||
			stream.deliveryMethod == SubtitleDeliveryMethod.EMBED ||
			stream.deliveryMethod == SubtitleDeliveryMethod.HLS -> selectSubtitleTrack(mediaSource, stream)

		stream.deliveryMethod == SubtitleDeliveryMethod.DROP || stream.deliveryMethod == null -> {
			Timber.i("Dropping subtitles")
			setSubtitleIndex(-1)
		}
	}
}

@OptIn(UnstableApi::class)
private fun PlaybackController.selectSubtitleTrack(mediaSource: MediaSourceInfo, stream: MediaStream) {
	val group = if (stream.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL) {
		findExternalSubtitleGroup(stream.index)
	} else {
		findEmbeddedSubtitleGroup(mediaSource, stream)
	}?.mediaTrackGroup

	if (group == null) {
		Timber.w("Failed to find correct subtitle group for method ${stream.deliveryMethod}")
		return setSubtitleIndex(-1)
	}

	Timber.i("Enabling subtitle group ${stream.index} via method ${stream.deliveryMethod}")
	mCurrentOptions.subtitleStreamIndex = stream.index
	with(mVideoManager.mExoPlayer.trackSelector!!) {
		parameters = parameters.buildUpon()
			.clearOverridesOfType(C.TRACK_TYPE_TEXT)
			.addOverride(TrackSelectionOverride(group, 0))
			.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
			.build()
	}
}

private fun Tracks.Group.isExternalSubtitle(index: Int) =
	length == 1 && getTrackFormat(0).id?.endsWith(":JF_EXTERNAL:$index") == true

private fun PlaybackController.findExternalSubtitleGroup(index: Int): Tracks.Group? =
	// Verify this is a group with a single format (the subtitles) that is added by us. Because ExoPlayer uses a
	// MergingMediaSource, each external subtitle format id is prefixed with its source index (normally starting at 1,
	// increasing for each external subttitle). So we only check the end of the id
	mVideoManager.mExoPlayer.currentTracks.groups.firstOrNull { group -> group.isExternalSubtitle(index) }

private fun PlaybackController.findEmbeddedSubtitleGroup(mediaSource: MediaSourceInfo, stream: MediaStream): Tracks.Group? {
	// The server does not send a reliable index in all cases, so calculate it manually
	val localIndex = mediaSource.mediaStreams.orEmpty()
		.filter { it.type == MediaStreamType.SUBTITLE }
		.filter {
			if (stream.deliveryMethod == SubtitleDeliveryMethod.EMBED) {
				// ExoPlayer exposes every subtitle track of the container, including the ones the server
				// would burn in (ASS/SSA without libass), so they must be counted to match its track groups
				!it.isExternal
			} else {
				it.deliveryMethod == SubtitleDeliveryMethod.EMBED || it.deliveryMethod == SubtitleDeliveryMethod.HLS
			}
		}
		.indexOf(stream)
		.takeIf { it != -1 }

	if (localIndex == null) {
		Timber.w("Failed to find local subtitle index")
		return null
	}

	return mVideoManager.mExoPlayer.currentTracks.groups
		.filter { it.type == C.TRACK_TYPE_TEXT }
		.filterNot { it.isExternalSubtitle(stream.index) }
		.getOrNull(localIndex)
}
