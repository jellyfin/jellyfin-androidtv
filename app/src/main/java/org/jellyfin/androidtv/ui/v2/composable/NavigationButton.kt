package org.jellyfin.androidtv.ui.v2.composable

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults

@Composable
fun NavigationButton(
	onClick: () -> Unit,
	prefix: @Composable () -> Unit,
	modifier: Modifier = Modifier,
	dense: Boolean = false,
	content: @Composable () -> Unit,
) {
	val buttonPadding = when {
		dense -> PaddingValues(4.dp)
		else -> PaddingValues(8.dp)
	}
	val contentPadding = when {
		dense -> PaddingValues(end = 8.dp)
		else -> PaddingValues(end = 4.dp)
	}
	val prefixSize = when {
		dense -> 28.dp
		else -> 20.dp
	}

	Button(
		onClick = onClick,
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent,
		),
		shape = JellyfinTheme.shapes.medium,
		contentPadding = buttonPadding,
		modifier = Modifier
			.fillMaxWidth()
			.then(modifier)
	) {
		Box(
			modifier = Modifier
				.size(prefixSize)
		) {
			prefix()
		}

		Spacer(
			modifier = Modifier
				.width(8.dp)
		)

		Box(
			modifier = Modifier
				.padding(contentPadding)
				.fillMaxWidth()
		) {
			content()
		}
	}
}
