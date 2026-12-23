package org.jellyfin.androidtv.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.rememberAsyncImagePainter
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.androidtv.util.apiclient.JellyfinImageSource
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.design.Tokens
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import java.util.Locale

/**
 * Hero area at the top of the home screen presenting the currently focused item,
 * in the style of a modern streaming service: logo (or large title), a meta line
 * and a short overview over a gradient scrim on top of the backdrop that
 * [org.jellyfin.androidtv.data.service.BackgroundService] already provides, plus
 * a large poster of the item on the right side, in front of the backdrop.
 *
 * This composable is purely presentational: it is not focusable and does not
 * participate in the focus handling between the toolbar and the rows.
 */
@Composable
fun HomeHero(
	item: BaseItemDto?,
	modifier: Modifier = Modifier,
) {
	Box(
		modifier = modifier
			.fillMaxWidth()
			.height(196.dp),
	) {
		if (item == null) return@Box

		// Gradient scrim over the backdrop so the hero text stays readable. The
		// backdrop itself is drawn behind this screen by AppBackground, and this
		// scrim also provides contrast when backdrops are disabled.
		Box(
			modifier = Modifier
				.matchParentSize()
				.background(
					Brush.horizontalGradient(
						colors = listOf(
							Color.Black.copy(alpha = 0.55f),
							Color.Black.copy(alpha = 0.25f),
							Color.Transparent,
						),
					),
				)
				.background(
					Brush.verticalGradient(
						colorStops = arrayOf(
							0f to Color.Transparent,
							0.7f to Color.Black.copy(alpha = 0.45f),
							1f to Color.Black.copy(alpha = 0.15f),
						),
					),
				),
		)

		// Text is constrained to the left portion of the hero so it can never
		// run underneath the poster on the right.
		Column(
			modifier = Modifier
				.align(Alignment.BottomStart)
				.padding(start = 48.dp, bottom = Tokens.Space.spaceMd)
				.widthIn(max = 560.dp),
			verticalArrangement = Arrangement.spacedBy(Tokens.Space.spaceSm),
		) {
			HeroTitle(item)

			val meta = remember(item) { item.heroMetaLine() }
			if (meta.isNotBlank()) {
				Text(
					text = meta,
					color = Tokens.Color.colorGrey100,
					fontSize = 14.sp,
					fontWeight = FontWeight.Medium,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
			}

			val overview = item.overview?.takeIf { it.isNotBlank() }
			if (overview != null) {
				Text(
					text = overview,
					color = Tokens.Color.colorGrey200,
					fontSize = 14.sp,
					lineHeight = 20.sp,
					maxLines = 3,
					overflow = TextOverflow.Ellipsis,
				)
			}
		}

		HeroPoster(
			item = item,
			modifier = Modifier
				.align(Alignment.CenterEnd)
				.padding(end = 48.dp, top = Tokens.Space.spaceSm, bottom = Tokens.Space.spaceSm),
		)
	}
}

/**
 * Large poster for the hero, shown on the right side in front of the backdrop.
 * Uses the item's primary (poster) image, falling back to the parent/series
 * poster and finally to a thumbnail cropped into the poster frame. When the
 * item has no suitable image the hero stays text-only.
 */
@Composable
private fun HeroPoster(
	item: BaseItemDto,
	modifier: Modifier = Modifier,
) {
	val api = koinInject<ApiClient>()
	val poster = remember(item) { item.heroPosterImage() } ?: return

	Image(
		painter = rememberAsyncImagePainter(poster.getUrl(api, maxHeight = 512)),
		contentDescription = item.name,
		contentScale = ContentScale.Crop,
		modifier = modifier
			.fillMaxHeight()
			.aspectRatio(2f / 3f)
			.shadow(elevation = 16.dp, shape = JellyfinTheme.shapes.large)
			.clip(JellyfinTheme.shapes.large),
	)
}

private fun BaseItemDto.heroPosterImage(): JellyfinImage? {
	// The item's own poster, or the parent (season/series) poster
	val primary = itemImages[ImageType.PRIMARY] ?: parentImages[ImageType.PRIMARY]
	if (primary != null) return primary

	// Series poster for episodes without a parent primary image
	val seriesPoster = seriesPrimaryImageTag?.let { tag ->
		seriesId?.let { series ->
			JellyfinImage(
				item = series,
				source = JellyfinImageSource.SERIES,
				type = ImageType.PRIMARY,
				tag = tag,
				blurHash = imageBlurHashes?.get(ImageType.PRIMARY)?.get(tag),
				aspectRatio = null,
				index = null,
			)
		}
	}
	if (seriesPoster != null) return seriesPoster

	// Fall back to a wide thumbnail, cropped into the poster frame by the caller
	return itemImages[ImageType.THUMB] ?: parentImages[ImageType.THUMB]
}

@Composable
private fun HeroTitle(item: BaseItemDto) {
	val api = koinInject<ApiClient>()
	val logo = remember(item) {
		item.itemImages[ImageType.LOGO] ?: item.parentImages[ImageType.LOGO]
	}

	if (logo != null) {
		Image(
			painter = rememberAsyncImagePainter(logo.getUrl(api, maxHeight = 160)),
			contentDescription = item.name,
			contentScale = ContentScale.Fit,
			modifier = Modifier
				.height(64.dp)
				.widthIn(max = 420.dp),
		)
	} else {
		val title = remember(item) {
			when {
				item.type == BaseItemKind.EPISODE && !item.seriesName.isNullOrBlank() -> item.seriesName
				else -> item.name
			}.orEmpty()
		}

		Text(
			text = title,
			color = Tokens.Color.colorWhite,
			fontSize = 36.sp,
			lineHeight = 40.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
		)
	}
}

private fun BaseItemDto.heroMetaLine(): String {
	val parts = mutableListOf<String>()

	val year = productionYear ?: premiereDate?.year
	if (year != null) parts.add(year.toString())

	runTimeTicks?.ticks?.let { parts.add(TimeUtils.formatMillis(it.inWholeMilliseconds)) }

	officialRating?.takeIf { it.isNotBlank() }?.let { parts.add(it) }

	communityRating?.let { parts.add(String.format(Locale.US, "%.1f", it)) }

	genres?.take(3)?.takeIf { it.isNotEmpty() }?.let { parts.add(it.joinToString(", ")) }

	return parts.joinToString("  •  ")
}
