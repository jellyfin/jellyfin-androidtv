package org.jellyfin.androidtv.ui.presentation

import android.content.Context
import android.graphics.Rect
import android.net.Uri
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject
import timber.log.Timber
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

private val HOVER_PREVIEW_DELAY = 300.milliseconds
private const val HOVER_PREVIEW_VOLUME = 0.5f
private const val DEFAULT_PREVIEW_ASPECT_RATIO = 16f / 9f
private const val MIN_PREVIEW_ASPECT_RATIO = 0.5f
private const val MAX_PREVIEW_ASPECT_RATIO = 3f
private const val PREVIEW_FADE_IN_DURATION_MS = 200L
private const val PREVIEW_OVERLAY_TRANSLATION_Z = 1000f
private const val PREVIEW_EDGE_MARGIN_DP = 12f
private const val MIN_SCALE = 0.01f

private val HOVER_PREVIEW_ITEM_TYPES = setOf(
	BaseItemKind.MOVIE,
	BaseItemKind.SERIES,
	BaseItemKind.SEASON,
	BaseItemKind.VIDEO,
	BaseItemKind.MUSIC_VIDEO,
)

private val VIDEO_FILE_EXTENSIONS = listOf(".mp4", ".m4v", ".mov", ".webm", ".mkv", ".m3u8", ".ts")

// Hosts that usually serve web pages instead of a directly playable media stream
private val UNSUPPORTED_URL_HOSTS = listOf(
	"youtube.com",
	"youtu.be",
	"youtube-nocookie.com",
	"vimeo.com",
	"dailymotion.com",
)

/**
 * Resolves preview videos (trailer or theme video) for library items.
 * Results are cached per item so scrubbing over cards does not repeat requests.
 */
class HoverPreviewRepository(
	private val api: ApiClient,
) {
	private data class CachedPreview(val url: String?)

	private val cache = LruCache<UUID, CachedPreview>(MAX_CACHE_ENTRIES)

	suspend fun resolve(itemId: UUID, fallbackItemId: UUID? = null): String? {
		cache.get(itemId)?.let { return it.url }

		val url = withContext(Dispatchers.IO) {
			resolveItem(itemId) ?: fallbackItemId
				?.takeIf { it != itemId }
				?.let { resolveItem(it) }
		}

		Timber.d("Hover preview resolved item=%s url=%s", itemId, url)
		cache.put(itemId, CachedPreview(url))
		return url
	}

	private suspend fun resolveItem(itemId: UUID): String? =
		resolveLocalTrailer(itemId)
			?: resolveRemoteTrailer(itemId)
			?: resolveThemeVideo(itemId)

	private suspend fun resolveLocalTrailer(itemId: UUID): String? {
		val trailers = api.userLibraryApi.getLocalTrailers(itemId = itemId).content
		val trailer = trailers.firstOrNull() ?: return null
		return getVideoStreamUrl(trailer.id)
	}

	private suspend fun resolveRemoteTrailer(itemId: UUID): String? {
		val item = api.userLibraryApi.getItem(itemId = itemId).content
		val candidates = item.remoteTrailers.orEmpty()
			.mapNotNull { it.url?.trim()?.takeIf(String::isNotEmpty) }

		// Prefer direct video files over generic URLs
		return candidates.firstOrNull(::hasVideoFileExtension)
			?: candidates.firstOrNull { !isUnsupportedPageUrl(it) }
	}

	private suspend fun resolveThemeVideo(itemId: UUID): String? {
		val media = api.libraryApi.getThemeMedia(
			itemId = itemId,
			inheritFromParent = false,
		).content
		val themeVideo = media.themeVideosResult?.items?.firstOrNull() ?: return null
		return getVideoStreamUrl(themeVideo.id)
	}

	private fun getVideoStreamUrl(trailerId: UUID): String = api.videosApi.getVideoStreamUrl(
		itemId = trailerId,
		static = true,
	)

	private fun hasVideoFileExtension(rawUrl: String): Boolean {
		val path = Uri.parse(rawUrl).path?.lowercase(Locale.ROOT) ?: return false
		return VIDEO_FILE_EXTENSIONS.any(path::endsWith)
	}

	private fun isUnsupportedPageUrl(rawUrl: String): Boolean {
		val uri = Uri.parse(rawUrl)
		val scheme = uri.scheme?.lowercase(Locale.ROOT)
		if (scheme != "http" && scheme != "https") return true

		val host = uri.host?.lowercase(Locale.ROOT) ?: return true
		return UNSUPPORTED_URL_HOSTS.any { host == it || host.endsWith(".$it") }
	}

	private companion object {
		const val MAX_CACHE_ENTRIES = 200
	}
}

/**
 * Waits briefly after a card gains focus and then resolves its preview URL.
 * Any focus, visibility, item or main playback state change cancels the pending work.
 */
@Composable
internal fun rememberHoverPreviewUrl(
	itemId: UUID?,
	itemType: BaseItemKind?,
	fallbackItemId: UUID?,
	enabled: Boolean,
	focused: Boolean,
	attached: Boolean,
): String? {
	val playbackManager = koinInject<PlaybackManager>()
	val playState by playbackManager.state.playState.collectAsState()
	val repository = koinInject<HoverPreviewRepository>()

	val eligible = enabled && itemId != null && itemType != null && itemType in HOVER_PREVIEW_ITEM_TYPES
	val playbackActive = playState == PlayState.PLAYING

	val url by produceState<String?>(
		null,
		itemId,
		fallbackItemId,
		enabled,
		focused,
		attached,
		eligible,
		playbackActive,
	) {
		value = null
		if (itemId == null || !focused || !attached || !eligible || playbackActive) return@produceState

		delay(HOVER_PREVIEW_DELAY)

		value = try {
			repository.resolve(itemId, fallbackItemId)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Timber.w(e, "Failed to resolve hover preview for item %s", itemId)
			null
		}
	}

	return url?.takeIf { focused && attached && eligible && !playbackActive }
}

/**
 * Renders the preview in a single overlay above the activity content so it can
 * expand horizontally beyond a portrait card while keeping the card's height.
 * The overlay is kept aligned with the anchor card while the row scrolls.
 */
@OptIn(UnstableApi::class)
class HoverPreviewOverlay(
	context: Context,
) {
	private val density = context.resources.displayMetrics.density

	private var anchorView: View? = null
	private var rootView: ViewGroup? = null
	private var playerView: PlayerView? = null
	private var currentPlayer: ExoPlayer? = null
	private var aspectRatio: Float = DEFAULT_PREVIEW_ASPECT_RATIO

	private val visibleRect = Rect()
	private val anchorLocation = IntArray(2)
	private val rootLocation = IntArray(2)

	private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
		updatePosition()
		true
	}

	fun show(anchor: View, exoPlayer: ExoPlayer) {
		cleanup()

		val root = findOverlayRoot(anchor) ?: return
		val view = LayoutInflater.from(anchor.context)
			.inflate(R.layout.view_hover_preview_player, root, false) as PlayerView
		view.apply {
			player = exoPlayer
			alpha = 0f
			isFocusable = false
			isFocusableInTouchMode = false
			isClickable = false
			importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
			translationZ = PREVIEW_OVERLAY_TRANSLATION_Z
		}

		anchorView = anchor
		rootView = root
		playerView = view
		currentPlayer = exoPlayer
		aspectRatio = DEFAULT_PREVIEW_ASPECT_RATIO

		root.addView(view, createLayoutParams(root, 0, 0))
		root.viewTreeObserver.addOnPreDrawListener(preDrawListener)
		updatePosition()
	}

	fun hide(exoPlayer: ExoPlayer) {
		if (currentPlayer !== exoPlayer) return
		cleanup()
	}

	fun setAspectRatio(ratio: Float) {
		if (!ratio.isFinite() || ratio <= 0f) return
		aspectRatio = ratio.coerceIn(MIN_PREVIEW_ASPECT_RATIO, MAX_PREVIEW_ASPECT_RATIO)
		updatePosition()
	}

	fun onFirstFrame(exoPlayer: ExoPlayer) {
		if (currentPlayer !== exoPlayer) return
		playerView?.animate()
			?.alpha(1f)
			?.setDuration(PREVIEW_FADE_IN_DURATION_MS)
			?.start()
	}

	private fun findOverlayRoot(anchor: View): ViewGroup? {
		val decorView = anchor.rootView
		return decorView.findViewById<ViewGroup>(android.R.id.content)
			?: (decorView as? ViewGroup)
	}

	private fun updatePosition() {
		val anchor = anchorView ?: return
		val root = rootView ?: return
		val view = playerView ?: return

		if (!anchor.isAttachedToWindow || root.width <= 0 || root.height <= 0 ||
			!anchor.getGlobalVisibleRect(visibleRect) || visibleRect.isEmpty
		) {
			if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
			return
		}

		anchor.getLocationInWindow(anchorLocation)
		root.getLocationInWindow(rootLocation)
		val anchorX = anchorLocation[0] - rootLocation[0]
		val anchorY = anchorLocation[1] - rootLocation[1]
		val anchorWidth = anchor.width
		val anchorHeight = anchor.height
		if (anchorWidth <= 0 || anchorHeight <= 0) {
			if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
			return
		}

		// Leanback applies the focus zoom animation to a wrapper view above the card,
		// so include every ancestor scale when sizing the preview.
		val (scaleX, scaleY) = anchor.cumulativeScale()
		val visualWidth = (anchorWidth * scaleX).roundToInt()
		val visualHeight = (anchorHeight * scaleY).roundToInt()

		val margin = (PREVIEW_EDGE_MARGIN_DP * density).roundToInt()
		// Portrait cards get a preview with the card height and a width derived from the
		// video aspect ratio, so landscape videos stay complete while extending sideways.
		val isPortraitCard = anchorHeight > anchorWidth
		val width = if (isPortraitCard) {
			(visualHeight * aspectRatio).roundToInt().coerceAtLeast(visualWidth)
		} else {
			visualWidth
		}
		val height = visualHeight

		val rootWidth = root.width
		val preferRight = anchorX + visualWidth / 2 < rootWidth / 2
		val rightX = anchorX
		val leftX = anchorX + visualWidth - width
		fun fits(x: Int) = x >= margin && x + width <= rootWidth - margin
		val desiredX = when {
			preferRight && fits(rightX) -> rightX
			!preferRight && fits(leftX) -> leftX
			fits(rightX) -> rightX
			fits(leftX) -> leftX
			preferRight -> rootWidth - margin - width
			else -> margin
		}
		val maxX = (rootWidth - margin - width).coerceAtLeast(margin)
		val targetX = desiredX.coerceIn(margin, maxX)

		val layoutParams = view.layoutParams
		if (layoutParams == null) {
			view.layoutParams = createLayoutParams(root, width, height)
		} else if (layoutParams.width != width || layoutParams.height != height) {
			layoutParams.width = width
			layoutParams.height = height
			view.layoutParams = layoutParams
		}
		view.x = targetX.toFloat()
		view.y = anchorY.toFloat()
		if (view.visibility != View.VISIBLE) view.visibility = View.VISIBLE
	}

	private fun View.cumulativeScale(): Pair<Float, Float> {
		var scaleX = 1f
		var scaleY = 1f
		var view: View? = this
		while (view != null) {
			scaleX *= view.scaleX
			scaleY *= view.scaleY
			view = view.parent as? View
		}
		return scaleX.coerceAtLeast(MIN_SCALE) to scaleY.coerceAtLeast(MIN_SCALE)
	}

	private fun createLayoutParams(root: ViewGroup, width: Int, height: Int): ViewGroup.LayoutParams =
		if (root is FrameLayout) FrameLayout.LayoutParams(width, height)
		else ViewGroup.LayoutParams(width, height)

	private fun cleanup() {
		val root = rootView
		if (root != null) {
			val observer = root.viewTreeObserver
			if (observer.isAlive) observer.removeOnPreDrawListener(preDrawListener)
		}
		playerView?.let { view ->
			view.animate().cancel()
			view.player = null
			(root ?: view.parent as? ViewGroup)?.removeView(view)
		}
		anchorView = null
		rootView = null
		playerView = null
		currentPlayer = null
	}
}

/**
 * Plays a resolved preview video in the overlay while this composition is active.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun HoverPreviewVideo(
	url: String,
	anchorView: View,
) {
	val httpDataSourceFactory = koinInject<HttpDataSource.Factory>()
	val overlay = koinInject<HoverPreviewOverlay>()

	var failed by remember(url) { mutableStateOf(false) }
	if (failed) return

	val exoPlayer = remember(url) {
		ExoPlayer.Builder(anchorView.context)
			.setMediaSourceFactory(
				DefaultMediaSourceFactory(
					DefaultDataSource.Factory(anchorView.context, httpDataSourceFactory)
				)
			)
			.build()
			.apply {
				repeatMode = Player.REPEAT_MODE_ONE
				volume = HOVER_PREVIEW_VOLUME
				setAudioAttributes(
					AudioAttributes.Builder()
						.setUsage(C.USAGE_MEDIA)
						.setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
						.build(),
					true,
				)
			}
	}

	DisposableEffect(exoPlayer, url, anchorView) {
		val listener = object : Player.Listener {
			override fun onVideoSizeChanged(videoSize: VideoSize) {
				if (videoSize.width > 0 && videoSize.height > 0) {
					overlay.setAspectRatio(
						videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
					)
				}
			}

			override fun onRenderedFirstFrame() {
				overlay.onFirstFrame(exoPlayer)
			}

			override fun onPlayerError(error: PlaybackException) {
				Timber.w(error, "Hover preview playback failed")
				failed = true
			}
		}

		overlay.show(anchorView, exoPlayer)
		exoPlayer.addListener(listener)
		exoPlayer.setMediaItem(MediaItem.fromUri(url))
		exoPlayer.prepare()
		exoPlayer.playWhenReady = true

		onDispose {
			exoPlayer.removeListener(listener)
			overlay.hide(exoPlayer)
			exoPlayer.stop()
			exoPlayer.release()
		}
	}
}
