package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.playback.setSubtitleIndex
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SecondarySubtitleController
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SecondarySubtitleEligibility
import org.jellyfin.androidtv.ui.playback.updateSecondarySubtitles
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber

class ClosedCaptionsAction(
	context: Context,
	customPlaybackTransportControlGlue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, customPlaybackTransportControlGlue) {
	private var popup: PopupMenu? = null

	/**
	 * The menu to open once the current popup is dismissed. The secondary menu goes back to the primary menu by default, so
	 * the back key returns to the primary menu like the Back row does.
	 */
	private var nextMenu = NextMenu.NONE

	init {
		initializeWithIcon(R.drawable.ic_select_subtitle)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		if (playbackController.currentStreamInfo == null) {
			Timber.w("StreamInfo null trying to obtain subtitles")
			Toast.makeText(context, "Unable to obtain subtitle info", Toast.LENGTH_LONG).show()
			return
		}

		videoPlayerAdapter.leanbackOverlayFragment.setFading(false)
		removePopup()
		showPrimaryMenu(playbackController, videoPlayerAdapter, context, view)
	}

	fun removePopup() {
		nextMenu = NextMenu.NONE
		popup?.dismiss()
	}

	private fun showPrimaryMenu(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		nextMenu = NextMenu.NONE
		popup = PopupMenu(context, view, Gravity.END).apply {
			with(menu) {
				var order = 0
				add(PRIMARY_GROUP, -1, order++, context.getString(R.string.lbl_none)).apply {
					isChecked = playbackController.subtitleStreamIndex == -1
				}

				for (sub in playbackController.currentMediaSource.mediaStreams.orEmpty()) {
					if (sub.type != MediaStreamType.SUBTITLE) continue

					add(PRIMARY_GROUP, sub.index, order++, sub.displayTitle).apply {
						isChecked = sub.index == playbackController.subtitleStreamIndex
					}
				}

				setGroupCheckable(PRIMARY_GROUP, true, true)

				playbackController.secondarySubtitleController
					?.takeIf { it.isAvailable }
					?.let { controller -> addSecondarySubtitleRow(context, playbackController, controller, order) }
			}
			setOnDismissListener { onPopupDismissed(playbackController, videoPlayerAdapter, context, view) }
			setOnMenuItemClickListener { item ->
				when (item.groupId) {
					PRIMARY_GROUP -> {
						playbackController.setSubtitleIndex(item.itemId)
						playbackController.updateSecondarySubtitles()
					}

					SECONDARY_ROW_GROUP -> nextMenu = NextMenu.SECONDARY
				}
				true
			}
		}
		popup?.show()
	}

	/**
	 * Shows the secondary subtitle menu: a Back row to the primary menu, then Off and the other subtitle tracks. Tracks that
	 * can't be a secondary are shown disabled.
	 */
	private fun showSecondaryMenu(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		val controller = playbackController.secondarySubtitleController?.takeIf { it.isAvailable }
		if (controller == null) {
			showPrimaryMenu(playbackController, videoPlayerAdapter, context, view)
			return
		}

		nextMenu = NextMenu.PRIMARY
		popup = PopupMenu(context, view, Gravity.END).apply {
			with(menu) {
				val streams = playbackController.currentMediaSource.mediaStreams.orEmpty()
				val primaryIndex = playbackController.subtitleStreamIndex

				var order = 0
				add(BACK_GROUP, Menu.NONE, order++, R.string.lbl_back)

				add(SECONDARY_GROUP, -1, order++, R.string.lbl_secondary_subtitle_off).apply {
					isChecked = controller.selectedIndex == -1
				}

				for (stream in streams) {
					// The primary track can't also be the secondary; picking the secondary as primary swaps them instead
					if (stream.type != MediaStreamType.SUBTITLE || stream.index == primaryIndex) continue

					val isEligible = SecondarySubtitleEligibility.isEligible(stream, primaryIndex)
					val title = if (isEligible) {
						stream.displayTitle
					} else {
						context.getString(R.string.lbl_secondary_subtitle_not_supported, stream.displayTitle)
					}

					add(SECONDARY_GROUP, stream.index, order++, title).apply {
						isChecked = stream.index == controller.selectedIndex
						isEnabled = isEligible
					}
				}

				setGroupCheckable(SECONDARY_GROUP, true, true)

				// Separates the Back row from the tracks
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setGroupDividerEnabled(true)
			}
			setOnDismissListener { onPopupDismissed(playbackController, videoPlayerAdapter, context, view) }
			setOnMenuItemClickListener { item ->
				if (item.groupId == SECONDARY_GROUP) {
					nextMenu = NextMenu.NONE
					playbackController.secondarySubtitleController?.select(item.itemId)
				}
				true
			}
		}
		popup?.show()
	}

	private fun onPopupDismissed(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		val next = nextMenu
		nextMenu = NextMenu.NONE
		popup = null

		when (next) {
			NextMenu.PRIMARY -> showPrimaryMenu(playbackController, videoPlayerAdapter, context, view)
			NextMenu.SECONDARY -> showSecondaryMenu(playbackController, videoPlayerAdapter, context, view)
			NextMenu.NONE -> videoPlayerAdapter.leanbackOverlayFragment.setFading(true)
		}
	}

	/**
	 * Adds the Secondary row after the primary tracks, showing the current secondary track or Off. It opens the secondary menu.
	 */
	private fun Menu.addSecondarySubtitleRow(
		context: Context,
		playbackController: PlaybackController,
		controller: SecondarySubtitleController,
		order: Int,
	) {
		val streams = playbackController.currentMediaSource.mediaStreams.orEmpty()
		val selected = streams.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == controller.selectedIndex }
		val selectedTitle = selected?.displayTitle ?: context.getString(R.string.lbl_secondary_subtitle_off)

		add(SECONDARY_ROW_GROUP, Menu.NONE, order, context.getString(R.string.lbl_secondary_subtitle, selectedTitle))

		// Separates the Secondary row from the primary tracks
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setGroupDividerEnabled(true)
	}

	private enum class NextMenu {
		NONE,
		PRIMARY,
		SECONDARY,
	}

	private companion object {
		const val PRIMARY_GROUP = 0
		const val SECONDARY_ROW_GROUP = 1
		const val SECONDARY_GROUP = 2
		const val BACK_GROUP = 3
	}
}
