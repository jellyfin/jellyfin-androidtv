package org.jellyfin.androidtv.ui.player.video.control

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.rememberPlayerPositionInfo
import org.jellyfin.playback.core.PlaybackManager
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Composable
internal fun PositionText(
	playbackManager: PlaybackManager,
) {
	val positionInfo by rememberPlayerPositionInfo(playbackManager, precision = 1.seconds)

	val includeHours = positionInfo.duration.inWholeMinutes >= 60 || positionInfo.active.inWholeMinutes >= 60
	val activeFormatted = positionInfo.active.formatted(includeHours)

	val text = when (positionInfo.duration) {
		Duration.ZERO -> activeFormatted
		else -> {
			val durationFormatted = positionInfo.duration.formatted(includeHours)
			"$activeFormatted / $durationFormatted"
		}
	}

	Text(
		text = text,
		style = LocalTextStyle.current.copy(color = Color.White)
	)
}

private fun Duration.formatted(includeHours: Boolean): String {
	val totalSeconds = inWholeSeconds
	val hours = totalSeconds / 3600
	val minutes = (totalSeconds % 3600) / 60
	val seconds = totalSeconds % 60

	return if (includeHours) "%02d:%02d:%02d".format(hours, minutes, seconds)
	else "%02d:%02d".format(minutes, seconds)
}
