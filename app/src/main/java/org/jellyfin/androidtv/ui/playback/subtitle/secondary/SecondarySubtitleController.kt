package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import android.content.Context
import androidx.media3.common.text.Cue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SecondarySubtitleRenderer.PrimaryMode
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.util.UUID

/**
 * Holds the secondary subtitle state of the legacy player and applies its rules. This is the only class the player and the
 * subtitle menu talk to.
 *
 * - The secondary is tied to one item and media source ([bind]); it's cleared when they change and kept when the same item
 *   restarts.
 * - It's only available outside Live TV, with at least two subtitle tracks and a primary subtitle ([isAvailable]).
 * - Setting the primary to None clears it, and picking the secondary as primary swaps the two ([onPrimaryChanged]).
 * - On a new item, [applySavedLanguage] picks the secondary in the language the user last picked.
 * - Loading is silent, like the primary subtitle. A failed load shows a toast and turns the secondary off, keeping the saved
 *   language so the next item tries again.
 *
 * All methods must be called on the main thread.
 */
class SecondarySubtitleController(
	private val loader: SecondarySubtitleLoader,
	private val display: Display,
	private val videoQueueManager: VideoQueueManager,
	private val notifier: Notifier,
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
	/**
	 * Shows the secondary subtitle. Implemented by [SecondarySubtitleRenderer].
	 */
	interface Display {
		var primaryMode: PrimaryMode
		fun setTimeline(timeline: SubtitleCueTimeline<Cue>?)
	}

	/**
	 * Tells the user about failed loads.
	 */
	fun interface Notifier {
		fun onLoadFailed()
	}

	private val scope = CoroutineScope(SupervisorJob() + dispatcher)
	private var loadJob: Job? = null
	private var released = false

	private var itemId: UUID? = null
	private var mediaSourceId: String? = null
	private var streams: List<MediaStream> = emptyList()
	private var defaultSubtitleIndex: Int? = null
	private var isLiveTv = false
	private var primaryIndex = NONE
	private var savedLanguageApplied = false

	/**
	 * The index of the secondary subtitle track, or -1 when it's off. Set as soon as a track is picked, while it's still loading.
	 */
	var selectedIndex: Int = NONE
		private set

	/**
	 * Whether a secondary subtitle can be picked for the current item.
	 */
	val isAvailable: Boolean
		get() = !released &&
			itemId != null &&
			mediaSourceId != null &&
			!isLiveTv &&
			primaryIndex != NONE &&
			streams.count { it.type == MediaStreamType.SUBTITLE } >= 2

	/**
	 * The tracks that can be picked as the secondary next to the current primary.
	 */
	val eligibleStreams: List<MediaStream>
		get() = SecondarySubtitleEligibility.eligibleStreams(streams, primaryIndex)

	/**
	 * Starts or continues playback of [mediaSource] of item [itemId]. A different item or media source clears the secondary;
	 * the same one (a restart inside the item) keeps it.
	 */
	fun bind(itemId: UUID, mediaSource: MediaSourceInfo, isLiveTv: Boolean) {
		if (released) return

		val isSameItem = itemId == this.itemId && mediaSource.id == mediaSourceId
		if (!isSameItem) {
			clearSelection()
			this.itemId = itemId
			mediaSourceId = mediaSource.id
			primaryIndex = NONE
			savedLanguageApplied = false
			display.primaryMode = PrimaryMode.NONE
		}

		streams = mediaSource.mediaStreams.orEmpty()
		defaultSubtitleIndex = mediaSource.defaultSubtitleStreamIndex
		this.isLiveTv = isLiveTv
		if (isLiveTv) clearSelection()
	}

	/**
	 * Called whenever the primary subtitle is set, with its track [index] (-1 for None) and how it's shown ([mode]).
	 */
	fun onPrimaryChanged(index: Int, mode: PrimaryMode) {
		if (released) return

		val previousPrimaryIndex = primaryIndex
		primaryIndex = index
		display.primaryMode = if (index == NONE) PrimaryMode.NONE else mode

		when {
			index == NONE -> clearSelection()

			// The secondary was picked as the primary: the previous primary becomes the secondary when it can be one
			index == selectedIndex -> {
				val previousPrimary = streams.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == previousPrimaryIndex }
				if (previousPrimary != null && isAvailable && SecondarySubtitleEligibility.isEligible(previousPrimary, index)) {
					saveLanguage(previousPrimary.language)
					startLoad(previousPrimary.index)
				} else {
					saveLanguage(OFF_LANGUAGE)
					clearSelection()
				}
			}
		}
	}

	/**
	 * Picks track [index] as the secondary, or turns it off with -1, and saves its language for the next item. Returns false
	 * when the track can't be picked.
	 */
	fun select(index: Int): Boolean {
		if (released) return false

		if (index == NONE) {
			saveLanguage(OFF_LANGUAGE)
			clearSelection()
			return true
		}

		if (!isAvailable) return false
		val stream = eligibleStreams.firstOrNull { it.index == index } ?: return false

		saveLanguage(stream.language)
		if (index != selectedIndex) startLoad(index)
		return true
	}

	/**
	 * Picks the secondary for a new item in the language the user last picked, once per item, after the primary is set. Does
	 * nothing when a secondary is already picked, the user turned it off, or no track matches.
	 */
	fun applySavedLanguage() {
		if (released || savedLanguageApplied) return
		savedLanguageApplied = true

		if (selectedIndex != NONE || !isAvailable) return

		val language = videoQueueManager.getLastPlayedSecondarySubtitleLanguageIsoCode()
		val stream = SecondarySubtitleEligibility.findByLanguage(streams, primaryIndex, language, defaultSubtitleIndex) ?: return
		startLoad(stream.index)
	}

	/**
	 * Clears the secondary and the loader cache and stops all loads. The controller can't be used afterwards.
	 */
	fun release() {
		if (released) return
		clearSelection()
		released = true
		scope.cancel()
		loader.clear()
		display.primaryMode = PrimaryMode.NONE
	}

	private fun startLoad(index: Int) {
		val itemId = itemId ?: return
		val mediaSourceId = mediaSourceId ?: return

		loadJob?.cancel()
		selectedIndex = index
		display.setTimeline(null)

		loadJob = scope.launch {
			val result = loader.load(itemId, mediaSourceId, index)
			if (selectedIndex != index) return@launch

			result
				.onSuccess { timeline -> display.setTimeline(timeline) }
				.onFailure {
					selectedIndex = NONE
					display.setTimeline(null)
					notifier.onLoadFailed()
				}
		}
	}

	private fun clearSelection() {
		loadJob?.cancel()
		loadJob = null
		selectedIndex = NONE
		display.setTimeline(null)
	}

	private fun saveLanguage(language: String?) = videoQueueManager.setLastPlayedSecondarySubtitleLanguageIsoCode(language)

	companion object {
		private const val NONE = -1

		// Saved as the language when the user turns the secondary off, like the primary subtitle does
		private const val OFF_LANGUAGE = ""

		private val ASS_CODECS = setOf("ass", "ssa")

		/**
		 * Returns how the primary subtitle [stream] is shown: drawn somewhere else when it's burned in or rendered by libass,
		 * and as cues otherwise.
		 */
		@JvmStatic
		fun primaryMode(stream: MediaStream?, burningSubs: Boolean, assDirectPlay: Boolean): PrimaryMode = when {
			stream == null -> PrimaryMode.NONE
			burningSubs -> PrimaryMode.EXTERNAL
			assDirectPlay &&
				stream.codec?.lowercase() in ASS_CODECS &&
				(stream.deliveryMethod == SubtitleDeliveryMethod.EMBED || stream.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL) ->
				PrimaryMode.EXTERNAL

			else -> PrimaryMode.CUES
		}

		/**
		 * Creates a controller that loads through the Jellyfin [api], shows through [renderer] and shows toasts in [context].
		 */
		@JvmStatic
		fun create(
			context: Context,
			api: ApiClient,
			renderer: SecondarySubtitleRenderer,
			videoQueueManager: VideoQueueManager,
		): SecondarySubtitleController {
			val appContext = context.applicationContext
			return SecondarySubtitleController(
				loader = SecondarySubtitleLoader.create(api),
				display = renderer,
				videoQueueManager = videoQueueManager,
				notifier = { Utils.showToast(appContext, R.string.msg_unable_load_subs) },
			)
		}
	}
}
