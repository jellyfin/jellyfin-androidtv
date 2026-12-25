package org.jellyfin.playback.core.model

import androidx.annotation.ColorInt

data class SubtitleAppearance(
	@ColorInt val textColor: Int,
	@ColorInt val backgroundColor: Int,
	@ColorInt val outlineColor: Int,
	val textWeight: Int,
	val textSizeDp: Float,
	val bottomPaddingFraction: Float,
)
