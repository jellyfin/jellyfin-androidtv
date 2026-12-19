package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import androidx.core.graphics.TypefaceCompat
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import org.jellyfin.androidtv.preference.UserPreferences

/**
 * The subtitle style from the user's preferences, shared by the primary and the secondary [SubtitleView] so both look the same.
 */
class SubtitleAppearance(
	val style: CaptionStyleCompat,
	val textSizeDip: Float,
	val bottomPaddingFraction: Float,
) {
	/**
	 * Applies this appearance to [view].
	 */
	fun applyTo(view: SubtitleView) {
		view.setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP, textSizeDip)
		view.setBottomPaddingFraction(bottomPaddingFraction)
		view.setStyle(style)
	}

	/**
	 * Returns the text size in pixels, as [SubtitleView] uses it.
	 */
	fun textSizePx(context: Context): Float =
		TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, textSizeDip, context.resources.displayMetrics)

	companion object {
		@JvmStatic
		fun fromPreferences(context: Context, userPreferences: UserPreferences): SubtitleAppearance {
			val strokeColor = userPreferences[UserPreferences.subtitleTextStrokeColor].toInt()
			val textWeight = userPreferences[UserPreferences.subtitlesTextWeight]

			val style = CaptionStyleCompat(
				userPreferences[UserPreferences.subtitlesTextColor].toInt(),
				userPreferences[UserPreferences.subtitlesBackgroundColor].toInt(),
				Color.TRANSPARENT,
				if (Color.alpha(strokeColor) == 0) CaptionStyleCompat.EDGE_TYPE_NONE else CaptionStyleCompat.EDGE_TYPE_OUTLINE,
				strokeColor,
				TypefaceCompat.create(context, Typeface.DEFAULT, textWeight, false),
			)

			return SubtitleAppearance(
				style = style,
				textSizeDip = userPreferences[UserPreferences.subtitlesTextSize],
				bottomPaddingFraction = userPreferences[UserPreferences.subtitlesOffsetPosition],
			)
		}
	}
}
