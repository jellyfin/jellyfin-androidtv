package org.jellyfin.androidtv.ui.base.popover

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.design.Tokens

@Composable
fun PopoverMenu(
	modifier: Modifier = Modifier,
	paddingValues: PaddingValues = PaddingValues(Tokens.Space.spaceXs),
	content: @Composable ColumnScope.() -> Unit,
) = Column(
	modifier = Modifier
		.padding(paddingValues)
		.width(IntrinsicSize.Max)
		.then(modifier)
) {
	content()
}

@Composable
fun PopoverMenuItem(
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	shape: Shape = JellyfinTheme.shapes.extraSmall,
	trailingContent: (@Composable () -> Unit)? = null,
	content: @Composable RowScope.() -> Unit,
) = Button(
	onClick = onClick,
	modifier = Modifier
		.fillMaxWidth()
		.then(modifier),
	shape = shape,
	colors = ButtonDefaults.colors(
		containerColor = JellyfinTheme.colorScheme.listButton,
		contentColor = JellyfinTheme.colorScheme.listHeadline,
		focusedContainerColor = JellyfinTheme.colorScheme.listButtonFocused,
		focusedContentColor = JellyfinTheme.colorScheme.listHeadline,
	),
	contentPadding = PaddingValues(
		horizontal = Tokens.Space.spaceMd,
		vertical = Tokens.Space.spaceSm,
	),
) {
	Row(
		modifier = Modifier.weight(1f),
		verticalAlignment = Alignment.CenterVertically,
	) {
		ProvideTextStyle(JellyfinTheme.typography.listHeadline) {
			content()
		}
	}

	trailingContent?.let { content ->
		Spacer(Modifier.width(Tokens.Space.spaceMd))

		content()
	}
}
