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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults

@Composable
fun PopoverMenu(
	modifier: Modifier = Modifier,
	paddingValues: PaddingValues = PaddingValues(4.dp),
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
	shape: Shape = RoundedCornerShape(3.dp),
	trailingContent: (@Composable () -> Unit)? = null,
	content: @Composable RowScope.() -> Unit,
) = Button(
	onClick = onClick,
	modifier = Modifier
		.fillMaxWidth()
		.then(modifier),
	shape = shape,
	colors = ButtonDefaults.colors(
		containerColor = Color.Transparent,
	),
) {
	Row(
		modifier = Modifier.weight(1f),
		verticalAlignment = Alignment.CenterVertically,
		content = content,
	)
	trailingContent?.let { content ->
		Spacer(Modifier.width(16.dp))

		content()
	}
}
