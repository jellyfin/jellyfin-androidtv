package org.jellyfin.androidtv.ui.player.video.control

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.popover.Popover
import org.jellyfin.playback.core.PlaybackManager

@Composable
internal fun PlaybackSpeedButton(
	playbackManager: PlaybackManager,
) = Box {
	var expanded by remember { mutableStateOf(false) }
	IconButton(
		onClick = { expanded = true },
	) {
		Icon(
			imageVector = ImageVector.vectorResource(R.drawable.ic_playback_speed),
			contentDescription = stringResource(R.string.lbl_playback_speed),
		)
	}

	Popover(
		expanded = expanded,
		onDismissRequest = { expanded = false },
		alignment = Alignment.TopCenter,
		offset = DpOffset(0.dp, (-5).dp),
	) {
		val speedOptions = setOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
		val currentSpeed by playbackManager.state.speed.collectAsState()
		val initialFocus = remember { FocusRequester() }
		val initialSpeed = remember { if (currentSpeed in speedOptions) currentSpeed else 1f }

		Column(
			modifier = Modifier
				.width(144.dp)
				.heightIn(max = 360.dp)
				.verticalScroll(rememberScrollState())
				.padding(4.dp),
		) {
			for (speed in speedOptions) {
				val modifier = if (speed == initialSpeed) Modifier.focusRequester(initialFocus) else Modifier
				ListButton(
					onClick = {
						playbackManager.state.setSpeed(speed)
						expanded = false
					},
					modifier = modifier,
					headingContent = { Text(stringResource(R.string.playback_speed_value, speed)) },
					trailingContent = { RadioButton(checked = currentSpeed == speed) },
				)
			}
		}

		LaunchedEffect(initialFocus) { initialFocus.requestFocus() }
	}
}
