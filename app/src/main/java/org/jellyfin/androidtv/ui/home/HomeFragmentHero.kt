package org.jellyfin.androidtv.ui.home

import android.net.Uri
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.delay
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
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import java.util.Locale

private val TRAILER_PREVIEW_DWELL = 2.seconds
private val TRAILER_PREVIEW_MAX_DURATION = 60.seconds
private const val YOUTUBE_EMBED_BASE_URL = "https://www.youtube-nocookie.com"
private const val YOUTUBE_VIDEO_ID_LENGTH = 11

/**
 * A playable trailer for the hero preview. Local trailers are streamed from
 * the user's own server; remote trailers are embedded from YouTube.
 */
private sealed interface TrailerPreviewSource {
	data class Local(val streamUrl: String) : TrailerPreviewSource
	data class YouTube(val videoId: String) : TrailerPreviewSource
}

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
	trailerPreviewsEnabled: Boolean = false,
) {
	Box(
		modifier = modifier
			.fillMaxWidth()
			.height(196.dp),
	) {
		if (item == null) return@Box

		// Trailer preview: when enabled, an item that stays focused plays a
		// muted trailer in place of the backdrop. The preview layer sits
		// below the scrim so the hero text and poster stay readable, and it
		// is torn down as soon as the focus moves or the cap is reached.
		val api = koinInject<ApiClient>()
		var previewSource by remember { mutableStateOf<TrailerPreviewSource?>(null) }

		LaunchedEffect(item.id, trailerPreviewsEnabled) {
			previewSource = null
			if (!trailerPreviewsEnabled) return@LaunchedEffect

			delay(TRAILER_PREVIEW_DWELL)
			previewSource = resolveTrailerPreview(api, item)

			if (previewSource != null) {
				delay(TRAILER_PREVIEW_MAX_DURATION)
				previewSource = null
			}
		}

		previewSource?.let { source ->
			TrailerPreview(
				source = source,
				onError = { previewSource = null },
				modifier = Modifier.matchParentSize(),
			)
		}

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


/**
 * Resolve a playable trailer for [item], preferring a local trailer streamed
 * from the server over a remote (YouTube) trailer. Returns null when the item
 * has no trailer that can be played in the hero.
 */
private suspend fun resolveTrailerPreview(api: ApiClient, item: BaseItemDto): TrailerPreviewSource? {
	// The home row items don't carry trailer fields - fetch the full item first
	val fullItem = try {
		api.userLibraryApi.getItem(item.id).content
	} catch (error: Exception) {
		Timber.w(error, "Unable to load full item for trailer preview")
		item
	}

	Timber.d(
		"Trailer preview for ${fullItem.name}: localTrailerCount=${fullItem.localTrailerCount}, " +
			"remoteTrailers=${fullItem.remoteTrailers?.size ?: 0}"
	)
	// Local trailer, streamed from the user's own server
	if ((fullItem.localTrailerCount ?: 0) > 0 && api.baseUrl != null && api.accessToken != null) {
		val trailers = try {
			api.userLibraryApi.getLocalTrailers(fullItem.id).content
		} catch (error: Exception) {
			Timber.w(error, "Unable to load local trailers for trailer preview")
			emptyList()
		}

		val trailer = trailers.firstOrNull()
		if (trailer != null) {
			return TrailerPreviewSource.Local(
				"${api.baseUrl}/Videos/${trailer.id}/stream?static=true&api_key=${api.accessToken}"
			)
		}
	}

	// Remote trailer, in practice a YouTube watch URL
	val videoId = fullItem.remoteTrailers.orEmpty()
		.firstNotNullOfOrNull { mediaUrl -> mediaUrl.url?.let(::extractYouTubeVideoId) }
	if (videoId != null) return TrailerPreviewSource.YouTube(videoId)

	Timber.d("Trailer preview: no playable trailer for ${fullItem.name}")
	return null
}

private fun extractYouTubeVideoId(url: String): String? {
	val uri = try {
		Uri.parse(url)
	} catch (error: Exception) {
		return null
	}

	val host = uri.host ?: return null
	val id = when {
		host.endsWith("youtu.be") -> uri.lastPathSegment
		host.endsWith("youtube.com") -> uri.getQueryParameter("v")
			?: uri.pathSegments.getOrNull(1)?.takeIf { uri.pathSegments.firstOrNull() == "embed" }

		else -> null
	}

	return id?.takeIf { it.length == YOUTUBE_VIDEO_ID_LENGTH }
}

@Composable
private fun TrailerPreview(
	source: TrailerPreviewSource,
	onError: () -> Unit,
	modifier: Modifier = Modifier,
) {
	when (source) {
		is TrailerPreviewSource.Local -> LocalTrailerPreview(
			streamUrl = source.streamUrl,
			onError = onError,
			modifier = modifier,
		)

		is TrailerPreviewSource.YouTube -> YouTubeTrailerPreview(
			videoId = source.videoId,
			onError = onError,
			modifier = modifier,
		)
	}
}

/**
 * Muted trailer playback with a bare ExoPlayer. This deliberately does not
 * use the app's playback stack: a preview must never report progress, change
 * a resume position or take over the real playback session.
 */
@Composable
private fun LocalTrailerPreview(
	streamUrl: String,
	onError: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val context = LocalContext.current
	var firstFrameRendered by remember { mutableStateOf(false) }

	val player = remember(streamUrl) {
		ExoPlayer.Builder(context).build().apply {
			volume = 0f
			repeatMode = Player.REPEAT_MODE_ONE
			addListener(object : Player.Listener {
				override fun onRenderedFirstFrame() {
					firstFrameRendered = true
				}

				override fun onPlayerError(error: PlaybackException) {
					Timber.w(error, "Trailer preview playback failed")
					onError()
				}
			})
			setMediaItem(MediaItem.fromUri(streamUrl))
			prepare()
			playWhenReady = true
		}
	}

	DisposableEffect(player) {
		onDispose { player.release() }
	}

	AndroidView(
		factory = { viewContext ->
			PlayerView(viewContext).apply {
				this.player = player
				useController = false
				resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
				isFocusable = false
				isFocusableInTouchMode = false
			}
		},
		modifier = modifier.alpha(if (firstFrameRendered) 1f else 0f),
	)
}

/**
 * Muted, non-interactive YouTube embed for remote trailers. The iframe is
 * pointer-events:none so the player never receives hover/click input and can
 * never surface its transport controls (play/pause/next) - the preview is
 * video only. Any load error silently removes the preview and leaves the
 * static hero in place.
 */
@Composable
private fun YouTubeTrailerPreview(
	videoId: String,
	onError: () -> Unit,
	modifier: Modifier = Modifier,
) {
	AndroidView(
		factory = { viewContext ->
			try {
				WebView(viewContext).apply {
					@Suppress("SetJavaScriptEnabled")
					settings.javaScriptEnabled = true
					settings.mediaPlaybackRequiresUserGesture = false
					isFocusable = false
					isFocusableInTouchMode = false
					isClickable = false
					setBackgroundColor(android.graphics.Color.BLACK)
					webViewClient = object : WebViewClient() {
						override fun onReceivedError(
							view: WebView?,
							request: WebResourceRequest?,
							error: WebResourceError?,
						) {
							super.onReceivedError(view, request, error)
							if (request?.isForMainFrame == true) onError()
						}
					}
					loadDataWithBaseURL(
						YOUTUBE_EMBED_BASE_URL,
						youtubeEmbedHtml(videoId),
						"text/html",
						"utf-8",
						null,
					)
				}
			} catch (error: Exception) {
				Timber.w(error, "Unable to create a WebView for the trailer preview")
				View(viewContext).also { it.post { onError() } }
			}
		},
		onRelease = { view ->
			if (view is WebView) {
				view.stopLoading()
				view.destroy()
			}
		},
		modifier = modifier,
	)
}

private fun youtubeEmbedHtml(videoId: String): String = """
	<!DOCTYPE html>
	<html>
	<head>
		<meta name="viewport" content="width=device-width, initial-scale=1.0">
		<style>html, body { margin: 0; padding: 0; background: #000; overflow: hidden; }</style>
	</head>
	<body>
		<div style="position: absolute; top: 50%; left: 0; width: 100%; padding-top: 56.25%; transform: translateY(-50%);">
			<iframe
				style="position: absolute; top: 0; left: 0; width: 100%; height: 100%; border: 0; pointer-events: none;"
				src="$YOUTUBE_EMBED_BASE_URL/embed/$videoId?autoplay=1&mute=1&controls=0&playsinline=1&rel=0&loop=1&playlist=$videoId&modestbranding=1&iv_load_policy=3&disablekb=1"
				allow="autoplay; encrypted-media"
				allowfullscreen>
			</iframe>
		</div>
	</body>
	</html>
""".trimIndent()
