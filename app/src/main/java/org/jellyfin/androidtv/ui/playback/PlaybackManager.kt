package org.jellyfin.androidtv.ui.playback

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.compat.PlaybackException
import org.jellyfin.androidtv.data.compat.StreamInfo
import org.jellyfin.androidtv.data.compat.VideoOptions
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.hlsSegmentApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackErrorCode
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import timber.log.Timber

private fun MediaSourceInfo.isInProgressRecording(): Boolean =
	isInfiniteStream && !supportsDirectPlay

private fun PlaybackInfoResponse.selectMediaSource(mediaSourceId: String?): MediaSourceInfo? =
	mediaSources.firstOrNull {
		mediaSourceId != null && it.id == mediaSourceId
	} ?: mediaSources.firstOrNull()

private fun createStreamInfo(
	api: ApiClient,
	options: VideoOptions,
	response: PlaybackInfoResponse,
	enableDirectPlay: Boolean = options.enableDirectPlay,
	enableDirectStream: Boolean = options.enableDirectStream,
): StreamInfo = StreamInfo().apply {
	val source = response.selectMediaSource(options.mediaSourceId)

	itemId = options.itemId
	mediaSource = source
	runTimeTicks = source?.runTimeTicks
	playSessionId = response.playSessionId

	if (source == null) return@apply

	if (enableDirectPlay && source.supportsDirectPlay) {
		playMethod = PlayMethod.DIRECT_PLAY
		container = source.container
		mediaUrl = when {
			source.isRemote && source.path != null -> source.path
			else -> api.videosApi.getVideoStreamUrl(
				itemId = itemId,
				container = container,
				mediaSourceId = source.id,
				static = true,
				tag = source.eTag,
				liveStreamId = source.liveStreamId,
			)
		}
	} else if (enableDirectStream && source.supportsDirectStream && source.transcodingUrl != null) {
		playMethod = PlayMethod.DIRECT_STREAM
		container = source.transcodingContainer
		mediaUrl = api.createUrl(requireNotNull(source.transcodingUrl), ignorePathParameters = true)
	} else if (source.supportsTranscoding && source.transcodingUrl != null) {
		playMethod = PlayMethod.TRANSCODE
		container = source.transcodingContainer
		mediaUrl = api.createUrl(requireNotNull(source.transcodingUrl), ignorePathParameters = true)
	}
}

class PlaybackManager(
	private val api: ApiClient
) {
	fun getVideoStreamInfo(
		lifecycleOwner: LifecycleOwner,
		options: VideoOptions,
		startTimeTicks: Long,
		callback: Response<StreamInfo>,
	) = lifecycleOwner.lifecycleScope.launch {
		getVideoStreamInfoInternal(options, startTimeTicks).fold(
			onSuccess = { callback.onResponse(it) },
			onFailure = { callback.onError(it as? Exception ?: Exception(it)) },
		)
	}

	fun changeVideoStream(
		lifecycleOwner: LifecycleOwner,
		stream: StreamInfo,
		options: VideoOptions,
		startTimeTicks: Long,
		callback: Response<StreamInfo>
	) = lifecycleOwner.lifecycleScope.launch {
		if (stream.playSessionId != null && stream.playMethod != PlayMethod.DIRECT_PLAY) {
			withContext(Dispatchers.IO) {
				api.hlsSegmentApi.stopEncodingProcess(api.deviceInfo.id, stream.playSessionId)
			}
		}

		getVideoStreamInfoInternal(options, startTimeTicks).fold(
			onSuccess = { callback.onResponse(it) },
			onFailure = { callback.onError(it as? Exception ?: Exception(it)) },
		)
	}

	private suspend fun requestPlaybackInfo(
		options: VideoOptions,
		startTimeTicks: Long,
		enableDirectPlay: Boolean,
		enableDirectStream: Boolean,
		mediaSourceId: String? = options.mediaSourceId,
	): PlaybackInfoResponse = withContext(Dispatchers.IO) {
		api.mediaInfoApi.getPostedPlaybackInfo(
			itemId = requireNotNull(options.itemId) { "Item id cannot be null" },
			data = PlaybackInfoDto(
				mediaSourceId = mediaSourceId,
				startTimeTicks = startTimeTicks,
				deviceProfile = options.profile,
				enableDirectStream = enableDirectStream,
				enableDirectPlay = enableDirectPlay,
				maxAudioChannels = options.maxAudioChannels,
				audioStreamIndex = options.audioStreamIndex.takeIf { it != null && it >= 0 },
				subtitleStreamIndex = options.subtitleStreamIndex,
				allowVideoStreamCopy = true,
				allowAudioStreamCopy = true,
				autoOpenLiveStream = true,
				alwaysBurnInSubtitleWhenTranscoding = options.alwaysBurnInSubtitleWhenTranscoding,
			)
		).content
	}

	private suspend fun getVideoStreamInfoInternal(
		options: VideoOptions,
		startTimeTicks: Long
	) = runCatching {
		var enableDirectPlay = options.enableDirectPlay
		var enableDirectStream = options.enableDirectStream
		var mediaSourceId = options.mediaSourceId
		var response = requestPlaybackInfo(options, startTimeTicks, enableDirectPlay, enableDirectStream, mediaSourceId)

		// In-progress Live TV recordings in the library can have a different runtime mediaSourceId
		// than the cached library item id, causing Jellyfin to return NO_COMPATIBLE_STREAM when
		// mediaSourceId is passed. Retry without mediaSourceId to let the server return the active source.
		if (response.errorCode == PlaybackErrorCode.NO_COMPATIBLE_STREAM && mediaSourceId != null) {
			Timber.i("PlaybackInfo returned NO_COMPATIBLE_STREAM with mediaSourceId=%s; retrying without mediaSourceId", mediaSourceId)
			mediaSourceId = null
			response = requestPlaybackInfo(options, startTimeTicks, enableDirectPlay, enableDirectStream, mediaSourceId)
		}

		if (response.errorCode != null) {
			Timber.w("PlaybackInfo error for item=%s: %s", options.itemId, response.errorCode)
			throw PlaybackException().apply {
				errorCode = response.errorCode!!
			}
		}

		// In-progress Live TV recordings report IsInfiniteStream=true and SupportsDirectPlay=false.
		// Direct streaming them yields an unindexed, non-seekable raw TS stream (or a null transcodingUrl).
		// Re-negotiate with DirectPlay/DirectStream disabled so Jellyfin serves a seekable HLS event playlist.
		val source = response.selectMediaSource(mediaSourceId)
		Timber.i(
			"PlaybackInfo item=%s directPlay=%s directStream=%s sourceDirectPlay=%s sourceDirectStream=%s sourceTranscode=%s infinite=%s subProto=%s transcodingUrl=%s",
			options.itemId,
			enableDirectPlay,
			enableDirectStream,
			source?.supportsDirectPlay,
			source?.supportsDirectStream,
			source?.supportsTranscoding,
			source?.isInfiniteStream,
			source?.transcodingSubProtocol,
			source?.transcodingUrl != null,
		)
		if (
			(enableDirectPlay || enableDirectStream) &&
			source != null &&
			source.isInProgressRecording() &&
			source.supportsTranscoding &&
			(source.transcodingUrl == null || source.transcodingSubProtocol != MediaStreamProtocol.HLS)
		) {
			Timber.i("Re-negotiating PlaybackInfo for in-progress recording with HLS transcode")
			enableDirectPlay = false
			enableDirectStream = false
			response = requestPlaybackInfo(options, startTimeTicks, enableDirectPlay, enableDirectStream, mediaSourceId)

			if (response.errorCode != null) {
				throw PlaybackException().apply {
					errorCode = response.errorCode!!
				}
			}
		}

		createStreamInfo(api, options, response, enableDirectPlay, enableDirectStream)
	}
}
