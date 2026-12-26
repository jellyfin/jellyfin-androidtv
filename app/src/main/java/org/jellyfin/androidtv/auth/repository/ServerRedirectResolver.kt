package org.jellyfin.androidtv.auth.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import timber.log.Timber
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/**
 * Result of resolving redirects for a server entry address.
 *
 * @property resolvedAddress Final normalized base URL to connect to directly.
 * @property redirectSourceAddress Original entry URL if any temporary redirect (302/307) was followed; otherwise null.
 */
data class ResolvedServerAddress(
	val resolvedAddress: String,
	val redirectSourceAddress: String? = null,
)

/**
 * Resolves HTTP redirects (301/302/307/308) for server entry addresses with safety checks
 * (bounded hop count and blocking HTTPS-to-HTTP downgrades).
 */
interface ServerRedirectResolver {
	suspend fun resolve(address: String): ResolvedServerAddress
}

class OkHttpServerRedirectResolver(
	private val clientProvider: () -> OkHttpClient,
) : ServerRedirectResolver {
	constructor(
		okHttpFactory: OkHttpFactory,
		httpClientOptions: HttpClientOptions,
	) : this(
		clientProvider = {
			okHttpFactory.createClient(
				httpClientOptions.copy(
					followRedirects = false,
					connectTimeout = maxOf(httpClientOptions.connectTimeout, MIN_PROBE_CONNECT_TIMEOUT),
				)
			).newBuilder()
				.followRedirects(false)
				.followSslRedirects(false)
				.build()
		}
	)

	private val client by lazy(clientProvider)

	override suspend fun resolve(address: String): ResolvedServerAddress = withContext(Dispatchers.IO) {
		val initialUrl = address.trim().toHttpUrlOrNull()
			?: return@withContext ResolvedServerAddress(address)
		val normalizedInitial = initialUrl.toNormalizedBaseAddress()

		// Probe /System/Info/Public first so direct Jellyfin servers match in one request without hitting /web/ redirects
		val publicInfoResult = resolveViaPublicInfo(initialUrl, normalizedInitial)
		if (publicInfoResult != null) return@withContext publicInfoResult

		// Fall back to the original entry path for reverse proxies or CDNs that only redirect "/"
		resolveViaRootPath(initialUrl, normalizedInitial)
			?: ResolvedServerAddress(address)
	}

	private fun resolveViaPublicInfo(
		initialUrl: HttpUrl,
		normalizedInitial: String,
	): ResolvedServerAddress? {
		var currentBaseUrl = initialUrl
		var redirected = false
		var hasTemporaryRedirect = false

		repeat(MAX_REDIRECTS) {
			val probeUrl = currentBaseUrl.appendPath(PUBLIC_SYSTEM_INFO_PATH)
			val probeResult = executeProbe(probeUrl)
			if (probeResult == null) {
				// Keep the already resolved target so discovery can retry it and surface the real error
				return if (redirected) {
					buildResult(currentBaseUrl, normalizedInitial, redirected = true, hasTemporaryRedirect)
				} else {
					null
				}
			}

			when {
				probeResult.isSuccessful -> {
					return buildResult(currentBaseUrl, normalizedInitial, redirected, hasTemporaryRedirect)
				}

				probeResult.isRedirect -> {
					val targetUrl = resolveSafeRedirectTarget(probeUrl, probeResult.location) ?: return null
					if (probeResult.isTemporaryRedirect) hasTemporaryRedirect = true
					redirected = true

					// Strip /System/Info/Public when preserved in Location; otherwise treat the target as the new base URL
					currentBaseUrl = targetUrl.stripPublicSystemInfoSuffix() ?: targetUrl
				}

				else -> {
					// After following at least one redirect, return the resolved base URL so discovery reports the error;
					// on a non-2xx/3xx first hop (e.g. 404), return null to fall back to root-path probing
					return if (redirected) {
						buildResult(currentBaseUrl, normalizedInitial, redirected = true, hasTemporaryRedirect)
					} else {
						null
					}
				}
			}
		}

		Timber.w("Reached max redirects (%d) while probing %s", MAX_REDIRECTS, normalizedInitial)
		return null
	}

	private fun resolveViaRootPath(
		initialUrl: HttpUrl,
		normalizedInitial: String,
	): ResolvedServerAddress? {
		var currentUrl = initialUrl
		var redirected = false
		var hasTemporaryRedirect = false

		repeat(MAX_REDIRECTS) {
			val probeResult = executeProbe(currentUrl)
			if (probeResult == null) {
				return if (redirected) {
					buildResult(currentUrl, normalizedInitial, redirected = true, hasTemporaryRedirect)
				} else {
					null
				}
			}

			if (!probeResult.isRedirect) {
				return if (redirected) {
					buildResult(currentUrl, normalizedInitial, redirected = true, hasTemporaryRedirect)
				} else {
					null
				}
			}

			val targetUrl = resolveSafeRedirectTarget(currentUrl, probeResult.location) ?: return null
			val webBaseUrl = targetUrl.stripWebClientSuffix()
			if (webBaseUrl != null) {
				return resolveWebClientRedirect(
					currentUrl = currentUrl,
					webBaseUrl = webBaseUrl,
					normalizedInitial = normalizedInitial,
					alreadyRedirected = redirected,
					hasTemporaryRedirect = hasTemporaryRedirect || probeResult.isTemporaryRedirect,
				)
			}

			if (probeResult.isTemporaryRedirect) hasTemporaryRedirect = true
			redirected = true
			currentUrl = targetUrl
		}

		Timber.w("Reached max redirects (%d) while probing root path of %s", MAX_REDIRECTS, normalizedInitial)
		return null
	}

	private fun resolveWebClientRedirect(
		currentUrl: HttpUrl,
		webBaseUrl: HttpUrl,
		normalizedInitial: String,
		alreadyRedirected: Boolean,
		hasTemporaryRedirect: Boolean,
	): ResolvedServerAddress? {
		// Stop before following Jellyfin's own redirect to /web/ or /web/index.html and strip that suffix
		val pointsToCurrentBase = webBaseUrl.toNormalizedBaseAddress() == currentUrl.toNormalizedBaseAddress()
		val finalBase = if (pointsToCurrentBase) currentUrl else webBaseUrl
		val effectiveRedirected = alreadyRedirected || !pointsToCurrentBase

		return if (effectiveRedirected) {
			buildResult(finalBase, normalizedInitial, redirected = true, hasTemporaryRedirect)
		} else {
			null
		}
	}

	private fun buildResult(
		finalUrl: HttpUrl,
		normalizedInitial: String,
		redirected: Boolean,
		hasTemporaryRedirect: Boolean,
	): ResolvedServerAddress {
		val normalizedFinal = finalUrl.toNormalizedBaseAddress()
		val sourceAddress = if (redirected && hasTemporaryRedirect && normalizedFinal != normalizedInitial) {
			normalizedInitial
		} else {
			null
		}
		return ResolvedServerAddress(
			resolvedAddress = normalizedFinal,
			redirectSourceAddress = sourceAddress,
		)
	}

	private fun executeProbe(url: HttpUrl): ProbeResponse? {
		val request = Request.Builder()
			.url(url)
			.get()
			.build()

		return try {
			client.newCall(request).execute().use { response ->
				ProbeResponse(
					code = response.code,
					location = response.header("Location"),
				)
			}
		} catch (err: IOException) {
			Timber.d(err, "Redirect probe failed for %s", url)
			null
		}
	}

	private fun resolveSafeRedirectTarget(currentUrl: HttpUrl, location: String?): HttpUrl? {
		if (location.isNullOrBlank()) return null

		val targetUrl = currentUrl.resolve(location) ?: return null
		if (targetUrl.scheme != "http" && targetUrl.scheme != "https") {
			Timber.w("Blocked redirect to unsupported scheme: %s", targetUrl.scheme)
			return null
		}
		if (currentUrl.isHttps && !targetUrl.isHttps) {
			Timber.w("Blocked insecure HTTPS-to-HTTP redirect from %s to %s", currentUrl, targetUrl)
			return null
		}

		return targetUrl
	}

	private data class ProbeResponse(
		val code: Int,
		val location: String?,
	) {
		val isSuccessful: Boolean get() = code in HTTP_OK_START..HTTP_OK_END
		val isTemporaryRedirect: Boolean get() = code == HTTP_FOUND || code == HTTP_TEMPORARY_REDIRECT
		val isRedirect: Boolean get() = code == HTTP_MOVED_PERMANENTLY ||
			code == HTTP_FOUND ||
			code == HTTP_TEMPORARY_REDIRECT ||
			code == HTTP_PERMANENT_REDIRECT
	}

	companion object {
		private const val MAX_REDIRECTS = 5
		private const val PUBLIC_SYSTEM_INFO_PATH = "System/Info/Public"
		private val MIN_PROBE_CONNECT_TIMEOUT = 10.seconds
		private const val HTTP_OK_START = 200
		private const val HTTP_OK_END = 299
		private const val HTTP_MOVED_PERMANENTLY = 301
		private const val HTTP_FOUND = 302
		private const val HTTP_TEMPORARY_REDIRECT = 307
		private const val HTTP_PERMANENT_REDIRECT = 308
	}
}

private fun HttpUrl.appendPath(relativePath: String): HttpUrl = newBuilder()
	.addPathSegments(relativePath)
	.query(null)
	.fragment(null)
	.build()

private const val PUBLIC_INFO_SEGMENT_COUNT = 3
private const val WEB_INDEX_SEGMENT_COUNT = 2

private fun HttpUrl.stripPublicSystemInfoSuffix(): HttpUrl? {
	val segments = pathSegments.dropLastWhile { it.isEmpty() }
	if (segments.size < PUBLIC_INFO_SEGMENT_COUNT) return null

	val suffix = segments.takeLast(PUBLIC_INFO_SEGMENT_COUNT)
	val matches = suffix[0].equals("System", ignoreCase = true) &&
		suffix[1].equals("Info", ignoreCase = true) &&
		suffix[2].equals("Public", ignoreCase = true)
	if (!matches) return null

	return rebuildWithPathSegments(segments.dropLast(PUBLIC_INFO_SEGMENT_COUNT))
}

private fun HttpUrl.stripWebClientSuffix(): HttpUrl? {
	val segments = pathSegments.dropLastWhile { it.isEmpty() }
	if (segments.isEmpty()) return null

	return when {
		segments.last().equals("web", ignoreCase = true) ->
			rebuildWithPathSegments(segments.dropLast(1))

		segments.size >= WEB_INDEX_SEGMENT_COUNT &&
			segments[segments.size - WEB_INDEX_SEGMENT_COUNT].equals("web", ignoreCase = true) &&
			segments.last().equals("index.html", ignoreCase = true) ->
			rebuildWithPathSegments(segments.dropLast(WEB_INDEX_SEGMENT_COUNT))

		else -> null
	}
}

private fun HttpUrl.rebuildWithPathSegments(segments: List<String>): HttpUrl = newBuilder()
	.encodedPath("/")
	.apply {
		segments.forEach { addPathSegment(it) }
	}
	.query(null)
	.fragment(null)
	.build()

private fun HttpUrl.toNormalizedBaseAddress(): String {
	val cleanUrl = newBuilder()
		.query(null)
		.fragment(null)
		.build()
		.toString()

	return cleanUrl.trimEnd('/')
}
