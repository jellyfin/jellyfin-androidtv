package org.jellyfin.androidtv.ui.v2.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.indication.FocusBorderIndication
import org.jellyfin.androidtv.ui.composable.item.ItemCard
import org.jellyfin.androidtv.ui.composable.rememberImagePainter
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.v2.composable.Navigation
import org.jellyfin.androidtv.ui.v2.composable.NavigationLayout
import org.jellyfin.androidtv.ui.v2.extension.icon
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun LibrariesScreen() {
	val viewModel = koinViewModel<LibrariesScreenViewModel>()
	val userViews by viewModel.userViews.collectAsStateWithLifecycle()

	NavigationLayout(
		navigation = { Navigation() },
		content = { LibrariesScreenContent(userViews) },
	)
}

@Composable
private fun LibrariesScreenContent(
	userViews: List<BaseItemDto>?,
) = LazyVerticalGrid(
	columns = GridCells.Adaptive(160.dp),
	modifier = Modifier
		.fillMaxSize()
		.focusRestorer(),
	contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
	horizontalArrangement = Arrangement.spacedBy(16.dp),
	verticalArrangement = Arrangement.spacedBy(16.dp),
) {
	item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
		Text(
			text = stringResource(R.string.pref_libraries),
			color = JellyfinTheme.colorScheme.listHeader,
			style = JellyfinTheme.typography.listHeadline,
		)
	}

	items(
		items = userViews.orEmpty(),
		key = { userView -> userView.id.toString() }
	) { userView ->
		UserViewCard(
			userView = userView,
			onClick = {},
			modifier = Modifier.focusKey("library_${userView.id}"),
		)
	}
}

@Composable
private fun UserViewCard(
	userView: BaseItemDto,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val api = koinInject<ApiClient>()
	val image = remember(userView) {
		BaseItemDtoBaseRowItem(userView).getImage(ImageType.THUMB)
			?: userView.itemBackdropImages.firstOrNull()
	}
	val imageUrl = remember(image, api) { image?.getUrl(api) }
	val shape = JellyfinTheme.shapes.medium

	ItemCard(
		shape = shape,
		modifier = modifier
			.aspectRatio(16f / 9f)
			.clickable(
				interactionSource = null,
				indication = FocusBorderIndication(
					width = 2.dp,
					color = JellyfinTheme.colorScheme.onBackground,
					shape = shape,
				),
				role = Role.Button,
				onClick = onClick,
			),
		image = {
			val painter = rememberImagePainter(
				model = imageUrl,
				blurHash = image?.blurHash,
				blurHashSize = IntSize(48, 27),
				contentScale = ContentScale.Crop,
			)

			if (painter != null) {
				Image(
					painter = painter,
					contentDescription = userView.name,
					contentScale = ContentScale.Crop,
					modifier = Modifier.fillMaxSize(),
				)
			} else {
				UserViewCardFallback(userView, modifier = Modifier.align(Alignment.Center))
			}
		},
	)
}

@Composable
private fun UserViewCardFallback(
	userView: BaseItemDto,
	modifier: Modifier = Modifier,
) = Column(
	modifier = modifier.padding(horizontal = 8.dp),
	horizontalAlignment = Alignment.CenterHorizontally,
	verticalArrangement = Arrangement.spacedBy(4.dp),
) {
	Icon(
		painter = painterResource((userView.collectionType ?: CollectionType.UNKNOWN).icon),
		contentDescription = null,
		modifier = Modifier.size(32.dp),
		tint = JellyfinTheme.colorScheme.onBackground,
	)
	Text(
		text = userView.name.orEmpty(),
		color = JellyfinTheme.colorScheme.onBackground,
		fontSize = 14.sp,
		textAlign = TextAlign.Center,
		maxLines = 2,
		overflow = TextOverflow.Ellipsis,
	)
}
