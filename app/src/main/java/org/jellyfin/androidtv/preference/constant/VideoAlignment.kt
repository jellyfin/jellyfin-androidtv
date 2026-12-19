package org.jellyfin.androidtv.preference.constant

import android.view.Gravity
import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

enum class VideoAlignment(
	override val nameRes: Int,
	val gravity: Int,
) : PreferenceEnum {
	/**
	 * Aligns the video vertically to the center of the screen.
	 */
	CENTER(R.string.lbl_video_alignment_center, Gravity.CENTER),

	/**
	 * Aligns the video to the top of the screen.
	 */
	TOP(R.string.lbl_video_alignment_top, Gravity.TOP or Gravity.CENTER_HORIZONTAL),

	/**
	 * Aligns the video to the bottom of the screen.
	 */
	BOTTOM(R.string.lbl_video_alignment_bottom, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL),
}
