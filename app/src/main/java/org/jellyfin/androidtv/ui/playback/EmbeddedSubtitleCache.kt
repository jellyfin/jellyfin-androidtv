package org.jellyfin.androidtv.ui.playback

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.data.compat.StreamInfo
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.koin.java.KoinJavaComponent
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Directory (inside the cache directory) used for server extracted copies of embedded subtitles.
 */
private const val SIDECAR_CACHE_DIRECTORY = "embedded-subtitles"

/**
 * Downloads survive the fragment that started them, so awaiting the same subtitle from another
 * screen is possible. The scope is application wide on purpose.
 */
private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val downloadJobs = mutableMapOf<String, Deferred<Boolean>>()

/**
 * The server extracts embedded text subtitles on demand, which can take a while for large files.
 * Requesting such a subtitle while the video is playing competes with the video download and can
 * stall playback, so extracted subtitles are cached locally and fetched before playback starts.
 */
fun getSidecarSubtitleCacheFile(
	context: Context,
	itemId: UUID,
	mediaSourceId: String,
	streamIndex: Int,
	mediaTag: String?,
): File = File(
	File(context.cacheDir, SIDECAR_CACHE_DIRECTORY),
	buildString {
		append(itemId)
		append('_').append(mediaSourceId)
		append('_').append(streamIndex)
		if (!mediaTag.isNullOrEmpty()) append('_').append(mediaTag)
		append(".srt")
	},
)

fun getSidecarSubtitleCacheFile(
	context: Context,
	streamInfo: StreamInfo,
	streamIndex: Int,
): File {
	val mediaTag = runCatching {
		Uri.parse(streamInfo.mediaUrl).getQueryParameter("tag")
	}.getOrNull()

	return getSidecarSubtitleCacheFile(
		context = context,
		itemId = streamInfo.itemId,
		mediaSourceId = streamInfo.mediaSourceId,
		streamIndex = streamIndex,
		mediaTag = mediaTag,
	)
}

/**
 * Returns the cached copy of a server extracted subtitle, if one is available.
 */
fun getCachedSidecarSubtitleFile(
	context: Context,
	streamInfo: StreamInfo,
	streamIndex: Int,
): File? = getSidecarSubtitleCacheFile(context, streamInfo, streamIndex)
	.takeIf { it.isFile && it.length() > 0L }

/**
 * Starts fetching the server extracted copy of an embedded text subtitle without blocking. Used
 * when the details of an item are shown, so the extraction is usually finished before playback
 * starts.
 */
fun prefetchItemSubtitle(context: Context, item: BaseItemDto) {
	val itemId = item.id ?: return
	val mediaSource = item.mediaSources?.firstOrNull() ?: return
	val mediaSourceId = mediaSource.id ?: return

	val streams = mediaSource.mediaStreams.orEmpty()
	val candidates = streams.filter {
		it.type == MediaStreamType.SUBTITLE &&
			(it.deliveryMethod == null || it.deliveryMethod == SubtitleDeliveryMethod.EMBED) &&
			isTextSubtitleStream(it)
	}
	val stream = candidates.firstOrNull { it.index == mediaSource.defaultSubtitleStreamIndex }
		?: candidates.firstOrNull()
		?: return

	val cacheFile = getSidecarSubtitleCacheFile(
		context = context,
		itemId = itemId,
		mediaSourceId = mediaSourceId,
		streamIndex = stream.index,
		mediaTag = mediaSource.eTag,
	)
	if (cacheFile.isFile && cacheFile.length() > 0L) return

	val api = KoinJavaComponent.getKoin().get<ApiClient>()
	startDownload(
		url = getSidecarSubtitleUrl(api, itemId, mediaSourceId, stream.index),
		cacheFile = cacheFile,
	)
}

/**
 * Downloads the server extracted copy of the selected embedded text subtitle before playback
 * starts, so the extraction does not compete with the video download. Calls [onReady] when the
 * prefetch finished, failed, or was not needed. [onReady] is always called on the main thread.
 */
fun PlaybackController.prefetchEmbeddedSubtitle(
	streamInfo: StreamInfo,
	subtitleIndex: Int?,
	onReady: () -> Unit,
) {
	if (subtitleIndex == null || subtitleIndex < 0) {
		onReady()
		return
	}

	val stream = streamInfo.mediaSource?.mediaStreams
		?.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == subtitleIndex }
	if (stream == null || stream.deliveryMethod != SubtitleDeliveryMethod.EMBED || !isTextSubtitleStream(stream)) {
		onReady()
		return
	}

	val fragment = fragment
	val itemId = streamInfo.itemId
	val mediaSourceId = streamInfo.mediaSourceId
	if (fragment == null || itemId == null || mediaSourceId == null) {
		onReady()
		return
	}

	val context = fragment.requireContext()
	val cacheFile = getSidecarSubtitleCacheFile(context, streamInfo, stream.index)
	if (cacheFile.isFile && cacheFile.length() > 0L) {
		onReady()
		return
	}

	val api = KoinJavaComponent.getKoin().get<ApiClient>()
	val download = startDownload(
		url = getSidecarSubtitleUrl(api, itemId, mediaSourceId, stream.index),
		cacheFile = cacheFile,
	)

	Timber.i("Waiting for embedded subtitle %s before playback", stream.index)
	fragment.showLoadingIndicator()

	fragment.lifecycleScope.launch {
		val success = download.await()
		Timber.i("Embedded subtitle %s ready (success=%s)", stream.index, success)
		fragment.hideLoadingIndicator()

		if (hasFragment()) onReady()
	}
}

private fun startDownload(
	url: String,
	cacheFile: File,
): Deferred<Boolean> {
	val key = cacheFile.absolutePath

	synchronized(downloadJobs) {
		downloadJobs[key]?.let { return it }

		val job = downloadScope.async(start = CoroutineStart.LAZY) {
			try {
				Timber.d("Fetching embedded subtitle from %s", url)
				runCatching {
					val dataSourceFactory = KoinJavaComponent.getKoin().get<HttpDataSource.Factory>()
					downloadSubtitle(dataSourceFactory, url, cacheFile)
				}.onFailure { throwable ->
					Timber.w(throwable, "Unable to fetch embedded subtitle")
				}.getOrDefault(false)
			} finally {
				synchronized(downloadJobs) { downloadJobs.remove(key) }
			}
		}

		downloadJobs[key] = job
		job.start()
		return job
	}
}

private fun downloadSubtitle(
	dataSourceFactory: HttpDataSource.Factory,
	url: String,
	target: File,
): Boolean {
	val dataSource = dataSourceFactory.createDataSource()
	try {
		dataSource.open(DataSpec(url.toUri()))

		val directory = target.parentFile ?: return false
		if (!directory.isDirectory && !directory.mkdirs()) return false

		val temporaryFile = File(directory, "${target.name}.tmp")
		FileOutputStream(temporaryFile).use { output ->
			val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
			while (true) {
				val read = dataSource.read(buffer, 0, buffer.size)
				if (read == -1) break
				output.write(buffer, 0, read)
			}
		}

		if (temporaryFile.length() == 0L) {
			temporaryFile.delete()
			return false
		}

		target.delete()
		return temporaryFile.renameTo(target)
	} finally {
		dataSource.close()
	}
}
