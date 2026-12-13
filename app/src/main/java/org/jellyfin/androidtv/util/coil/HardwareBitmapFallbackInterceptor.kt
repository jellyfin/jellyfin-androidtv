package org.jellyfin.androidtv.util.coil

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.allowHardware
import org.jellyfin.androidtv.preference.UserPreferences
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Automatically falls back to software bitmaps (ARGB_8888) when a device's gralloc/AHardwareBuffer
 * allocator fails to allocate hardware bitmaps (e.g., on Android TV projectors throwing
 * `OutOfMemoryError: failed to allocate hardware Bitmap!`), or when disabled manually via
 * developer settings.
 */
class HardwareBitmapFallbackInterceptor(
	private val isHardwareBitmapsDisabled: () -> Boolean,
) : Interceptor {
	private val hardwareBitmapsFailed = AtomicBoolean(false)

	constructor(userPreferences: UserPreferences) : this(
		isHardwareBitmapsDisabled = { userPreferences[UserPreferences.disableHardwareBitmaps] }
	)

	override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
		val request = chain.request

		if (hardwareBitmapsFailed.get() || isHardwareBitmapsDisabled()) {
			return chain.withRequest(request.withSoftwareBitmap()).proceed()
		}

		val result = try {
			chain.proceed()
		} catch (error: OutOfMemoryError) {
			if (request.allowHardware) {
				return retryWithSoftwareBitmap(chain, request, error)
			}
			throw error
		}

		if (result is ErrorResult && request.allowHardware && isHardwareBitmapAllocationError(result.throwable)) {
			return retryWithSoftwareBitmap(chain, request, result.throwable)
		}

		return result
	}

	private suspend fun retryWithSoftwareBitmap(
		chain: Interceptor.Chain,
		request: ImageRequest,
		error: Throwable,
	): ImageResult {
		if (hardwareBitmapsFailed.compareAndSet(false, true)) {
			Timber.w(error, "Hardware bitmap allocation failed; falling back to software bitmaps for subsequent image loads")
		}
		return chain.withRequest(request.withSoftwareBitmap()).proceed()
	}

	private fun ImageRequest.withSoftwareBitmap(): ImageRequest =
		if (allowHardware) newBuilder().allowHardware(false).build() else this

	private fun isHardwareBitmapAllocationError(throwable: Throwable): Boolean {
		var current: Throwable? = throwable
		while (current != null) {
			if (current is OutOfMemoryError) return true
			val message = current.message
			if (message != null && (
					message.contains("hardware Bitmap", ignoreCase = true) ||
					message.contains("AHardwareBuffer", ignoreCase = true)
				)
			) {
				return true
			}
			current = current.cause
		}
		return false
	}
}
