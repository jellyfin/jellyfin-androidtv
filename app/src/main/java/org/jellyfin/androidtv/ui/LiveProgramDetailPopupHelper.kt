package org.jellyfin.androidtv.ui

import androidx.lifecycle.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.playback.PlaybackControllerContainer
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.util.getActivity
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.jellyfin.sdk.model.api.request.GetRecordingsRequest
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.util.UUID

fun BaseItemDto.copyWithTimerId(
	timerId: String?,
) = copy(
	timerId = timerId,
)

fun BaseItemDto.copyWithSeriesTimerId(
	seriesTimerId: String?,
) = copy(
	seriesTimerId = seriesTimerId,
)

fun LiveProgramDetailPopup.cancelTimer(
	timerId: String,
	callback: () -> Unit,
) {
	val api by mContext.getActivity()!!.inject<ApiClient>()

	lifecycle.coroutineScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				api.liveTvApi.cancelTimer(timerId)
			}
		}.onSuccess {
			callback()
		}
	}
}

fun LiveProgramDetailPopup.cancelSeriesTimer(
	seriesTimerId: String,
	callback: () -> Unit,
) {
	val api by mContext.getActivity()!!.inject<ApiClient>()

	lifecycle.coroutineScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				api.liveTvApi.cancelSeriesTimer(seriesTimerId)
			}
		}.onSuccess {
			callback()
		}
	}
}

fun SeriesTimerInfoDto.asTimerInfoDto() = TimerInfoDto(
	id = id,
	type = type,
	serverId = serverId,
	externalId = externalId,
	channelId = channelId,
	externalChannelId = externalChannelId,
	channelName = channelName,
	channelPrimaryImageTag = channelPrimaryImageTag,
	programId = programId,
	externalProgramId = externalProgramId,
	name = name,
	overview = overview,
	startDate = startDate,
	endDate = endDate,
	serviceName = serviceName,
	priority = priority,
	prePaddingSeconds = prePaddingSeconds,
	postPaddingSeconds = postPaddingSeconds,
	isPrePaddingRequired = isPrePaddingRequired,
	parentBackdropItemId = parentBackdropItemId,
	parentBackdropImageTags = parentBackdropImageTags,
	isPostPaddingRequired = isPostPaddingRequired,
	keepUntil = keepUntil,
)

fun LiveProgramDetailPopup.recordProgram(
	programId: UUID,
	callback: (program: BaseItemDto) -> Unit,
) {
	val api by mContext.getActivity()!!.inject<ApiClient>()

	lifecycle.coroutineScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				val seriesTimer by api.liveTvApi.getDefaultTimer(programId.toString())
				val timer = seriesTimer.asTimerInfoDto()
				api.liveTvApi.createTimer(timer)
				api.liveTvApi.getProgram(programId.toString()).content
			}
		}.onSuccess { program ->
			callback(program)
		}
	}
}

fun LiveProgramDetailPopup.recordSeries(
	programId: UUID,
	callback: (program: BaseItemDto) -> Unit,
) {
	val api by mContext.getActivity()!!.inject<ApiClient>()

	lifecycle.coroutineScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				val timer by api.liveTvApi.getDefaultTimer(programId.toString())
				api.liveTvApi.createSeriesTimer(timer)
				api.liveTvApi.getProgram(programId.toString()).content
			}
		}.onSuccess { program ->
			callback(program)
		}
	}
}

fun LiveProgramDetailPopup.getSeriesTimer(
	seriesTimerId: String,
	callback: (seriesTimer: SeriesTimerInfoDto) -> Unit,
) {
	val api by mContext.getActivity()!!.inject<ApiClient>()

	lifecycle.coroutineScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				api.liveTvApi.getSeriesTimer(seriesTimerId).content
			}
		}.onSuccess { seriesTimer ->
			callback(seriesTimer)
		}
	}
}

fun LiveProgramDetailPopup.toggleFavorite(
	item: BaseItemDto,
	callback: (item: BaseItemDto) -> Unit,
) {
	val itemMutationRepository by mContext.getActivity()!!.inject<ItemMutationRepository>()

	lifecycle.coroutineScope.launch {
		runCatching {
			val userData = itemMutationRepository.setFavorite(
				item = item.id,
				favorite = !(item.userData?.isFavorite ?: false)
			)

			item.copy(userData = userData)
		}.onSuccess { item ->
			callback(item)
		}
	}
}

fun LiveProgramDetailPopup.findActiveRecording(
	program: BaseItemDto,
	callback: (recording: BaseItemDto) -> Unit,
) {
	val activity = mContext.getActivity() ?: return
	val api by activity.inject<ApiClient>()

	lifecycle.coroutineScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				val response by api.liveTvApi.getRecordings(
					GetRecordingsRequest(
						isInProgress = true,
						limit = 20,
					)
				)
				Timber.i(
					"findActiveRecording for program=%s channelId=%s found %d in-progress recordings",
					program.name,
					program.channelId,
					response.items.size,
				)
				response.items.firstOrNull { recording ->
					program.channelId != null && recording.channelId == program.channelId
				} ?: response.items.firstOrNull { recording ->
					program.name != null && recording.name.equals(program.name, ignoreCase = true)
				}
			}
		}.onSuccess { recording ->
			Timber.i("findActiveRecording matched recording=%s (%s)", recording?.id, recording?.name)
			if (recording != null) callback(recording)
		}.onFailure { error ->
			Timber.w(error, "findActiveRecording failed")
		}
	}
}

fun LiveProgramDetailPopup.playRecordingFromStart(
	recordingId: UUID,
) {
	val activity = mContext.getActivity() ?: return
	val api by activity.inject<ApiClient>()
	val playbackLauncher by activity.inject<PlaybackLauncher>()
	val playbackControllerContainer by activity.inject<PlaybackControllerContainer>()

	lifecycle.coroutineScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				api.userLibraryApi.getItem(recordingId).content
			}
		}.onSuccess { recording ->
			playbackLauncher.launch(
				context = mContext,
				items = listOf(recording),
				position = 0,
				replace = playbackControllerContainer.playbackController?.hasFragment() == true,
			)
		}
	}
}
