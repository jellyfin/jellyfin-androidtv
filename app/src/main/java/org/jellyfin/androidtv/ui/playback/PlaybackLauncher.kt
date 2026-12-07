package org.jellyfin.androidtv.ui.playback

import android.content.Context
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.rewrite.RewriteMediaManager
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.queue.Queue
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Utility class to launch the playback UI for an item.
 */
class PlaybackLauncher(
	private val videoQueueManager: VideoQueueManager,
	private val navigationRepository: NavigationRepository,
	private val userPreferences: UserPreferences,
	private val playbackManager: PlaybackManager,
	private val playbackControllerContainer: PlaybackControllerContainer,
	private val api: ApiClient,
) {
	private val BaseItemDto.supportsExternalPlayer
		get() = when (type) {
			BaseItemKind.MOVIE,
			BaseItemKind.EPISODE,
			BaseItemKind.VIDEO,
			BaseItemKind.SERIES,
			BaseItemKind.SEASON,
			BaseItemKind.RECORDING,
			BaseItemKind.TV_CHANNEL,
			BaseItemKind.PROGRAM,
				-> true

			else -> false
		}

	@JvmOverloads
	fun launch(
		context: Context,
		items: List<BaseItemDto>,
		position: Int? = null,
		replace: Boolean = false,
		itemsPosition: Int = 0,
		shuffle: Boolean = false,
	) {
		val isAudio = items.any { it.mediaType == MediaType.AUDIO }

		if (isAudio) {
			val filteredItems = items.drop(itemsPosition)
			playbackManager.state.setPlaybackOrder(if (shuffle) PlaybackOrder.SHUFFLE else PlaybackOrder.DEFAULT)
			playbackManager.queue.clear()

			if (filteredItems.isNotEmpty()) {
				playbackManager.queue.addSupplier(RewriteMediaManager.BaseItemQueueSupplier(api, filteredItems, true))
				playbackManager.state.play()
			}
			navigationRepository.navigate(Destinations.nowPlaying)
		} else {
			val items = if (shuffle) items.shuffled() else items

			videoQueueManager.setCurrentVideoQueue(items.toList())
			videoQueueManager.setCurrentMediaPosition(itemsPosition)

			if (items.isEmpty()) return

			if (userPreferences[UserPreferences.useExternalPlayer] && items.all { it.supportsExternalPlayer }) {
				context.startActivity(ActivityDestinations.externalPlayer(context, position?.milliseconds ?: Duration.ZERO))
			} else if (userPreferences[UserPreferences.playbackRewriteVideoEnabled]) {
				val destination = Destinations.videoPlayerNew(position)
				navigationRepository.navigate(destination, replace)
			} else {
				val destination = Destinations.videoPlayer(position)
				navigationRepository.navigate(destination, replace)
			}
		}
	}

	fun addToQueue(
		context: Context,
		items: List<BaseItemDto>,
	) {
		if (items.isEmpty()) return

		val isAudio = items.any { it.mediaType == MediaType.AUDIO }

		if (isAudio) {
			val wasEmpty = playbackManager.queue.entryIndex.value == Queue.INDEX_NONE
			playbackManager.queue.addSupplier(RewriteMediaManager.BaseItemQueueSupplier(api, items, true))
			if (wasEmpty) playbackManager.state.play()
		} else {
			val playbackController = playbackControllerContainer.playbackController
			when {
				userPreferences[UserPreferences.playbackRewriteVideoEnabled] &&
					playbackManager.queue.entry.value?.baseItem?.mediaType == MediaType.VIDEO -> {
					videoQueueManager.addToVideoQueue(items)
					playbackManager.queue.addSupplier(RewriteMediaManager.BaseItemQueueSupplier(api, items, false))
				}

				playbackController?.hasFragment() == true -> {
					videoQueueManager.addToVideoQueue(items)
					playbackController.addItems(items)
				}

				else -> launch(context, items)
			}
		}
	}
}
