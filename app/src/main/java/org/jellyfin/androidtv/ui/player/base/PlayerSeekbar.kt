package org.jellyfin.androidtv.ui.player.base

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import org.jellyfin.androidtv.ui.base.Seekbar
import org.jellyfin.androidtv.ui.base.SeekbarColors
import org.jellyfin.androidtv.ui.base.SeekbarDefaults
import org.jellyfin.androidtv.ui.composable.rememberPlayerPositionInfo
import org.jellyfin.androidtv.ui.composable.rememberQueueEntry
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.baseItemFlow
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun PlayerSeekbar(
	modifier: Modifier = Modifier,
	colors: SeekbarColors = SeekbarDefaults.colors(),
	playbackManager: PlaybackManager = koinInject<PlaybackManager>(),
) {
	val positionInfo = rememberPlayerPositionInfo(playbackManager, precision = 100.milliseconds)
	val duration by remember(positionInfo) {
		derivedStateOf { positionInfo.value.duration }
	}
	val seekForwardAmount = remember { playbackManager.options.defaultFastForwardAmount() }
	val seekRewindAmount = remember { playbackManager.options.defaultRewindAmount() }

	val entry by rememberQueueEntry(playbackManager)
	val chapters = key(entry) {
		val itemFlow = remember { entry?.baseItemFlow }
		itemFlow?.collectAsState(entry?.baseItem)?.value?.chapters
	}

	Seekbar(
		progress = { positionInfo.value.active },
		buffer = { positionInfo.value.buffer },
		duration = duration,
		seekForwardAmount = seekForwardAmount,
		seekRewindAmount = seekRewindAmount,
		onScrubbing = { scrubbing -> playbackManager.state.setScrubbing(scrubbing) },
		onSeek = { progress -> playbackManager.state.seek(progress) },
		modifier = modifier,
		colors = colors,
		enabled = duration > Duration.ZERO,
		boundaries = chapters
			.orEmpty()
			.map { it.startPositionTicks.ticks },
	)
}
