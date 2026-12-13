package org.jellyfin.androidtv.util.coil

import android.content.Context
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import java.io.IOException

private class FakeChain(
	override val request: ImageRequest,
	override val size: Size = Size.ORIGINAL,
	private val onProceed: (ImageRequest) -> ImageResult,
) : Interceptor.Chain {
	override fun withRequest(request: ImageRequest): Interceptor.Chain =
		FakeChain(request, size, onProceed)

	override fun withSize(size: Size): Interceptor.Chain =
		FakeChain(request, size, onProceed)

	override suspend fun proceed(): ImageResult = onProceed(request)
}

class HardwareBitmapFallbackInterceptorTest : FunSpec({
	val context = mockk<Context>(relaxed = true)

	fun createRequest(allowHardware: Boolean = true): ImageRequest =
		ImageRequest.Builder(context)
			.data("https://example.com/poster.jpg")
			.allowHardware(allowHardware)
			.build()

	test("proceeds normally with hardware bitmaps when healthy") {
		val interceptor = HardwareBitmapFallbackInterceptor { false }
		val seenAllowHardware = mutableListOf<Boolean>()
		val success = mockk<SuccessResult>()

		val result = interceptor.intercept(
			FakeChain(createRequest(allowHardware = true)) { req ->
				seenAllowHardware += req.allowHardware
				success
			}
		)

		result shouldBe success
		seenAllowHardware shouldBe listOf(true)
	}

	test("retries with software bitmap on OutOfMemoryError ErrorResult and remembers fallback") {
		val interceptor = HardwareBitmapFallbackInterceptor { false }
		val seenAllowHardware = mutableListOf<Boolean>()
		val success = mockk<SuccessResult>()

		val firstResult = interceptor.intercept(
			FakeChain(createRequest(allowHardware = true)) { req ->
				seenAllowHardware += req.allowHardware
				if (req.allowHardware) {
					ErrorResult(null, req, OutOfMemoryError("failed to allocate hardware Bitmap!"))
				} else {
					success
				}
			}
		)

		firstResult shouldBe success
		seenAllowHardware shouldBe listOf(true, false)

		// Subsequent requests immediately use software bitmaps without retrying
		val secondResult = interceptor.intercept(
			FakeChain(createRequest(allowHardware = true)) { req ->
				seenAllowHardware += req.allowHardware
				success
			}
		)

		secondResult shouldBe success
		seenAllowHardware shouldBe listOf(true, false, false)
	}

	test("retries with software bitmap when OutOfMemoryError is thrown directly") {
		val interceptor = HardwareBitmapFallbackInterceptor { false }
		val seenAllowHardware = mutableListOf<Boolean>()
		val success = mockk<SuccessResult>()

		val result = interceptor.intercept(
			FakeChain(createRequest(allowHardware = true)) { req ->
				seenAllowHardware += req.allowHardware
				if (req.allowHardware) {
					throw OutOfMemoryError("failed to allocate hardware Bitmap!")
				}
				success
			}
		)

		result shouldBe success
		seenAllowHardware shouldBe listOf(true, false)
	}

	test("does not trigger fallback on regular network IOException") {
		val interceptor = HardwareBitmapFallbackInterceptor { false }
		val seenAllowHardware = mutableListOf<Boolean>()
		val request = createRequest(allowHardware = true)
		val networkError = ErrorResult(null, request, IOException("timeout"))

		val firstResult = interceptor.intercept(
			FakeChain(request) { req ->
				seenAllowHardware += req.allowHardware
				networkError
			}
		)

		firstResult shouldBe networkError
		seenAllowHardware shouldBe listOf(true)

		// Next request still uses hardware bitmaps
		val success = mockk<SuccessResult>()
		interceptor.intercept(
			FakeChain(createRequest(allowHardware = true)) { req ->
				seenAllowHardware += req.allowHardware
				success
			}
		)
		seenAllowHardware shouldBe listOf(true, true)
	}

	test("forces software bitmaps immediately when disabled via preference") {
		val interceptor = HardwareBitmapFallbackInterceptor { true }
		val seenAllowHardware = mutableListOf<Boolean>()
		val success = mockk<SuccessResult>()

		val result = interceptor.intercept(
			FakeChain(createRequest(allowHardware = true)) { req ->
				seenAllowHardware += req.allowHardware
				success
			}
		)

		result shouldBe success
		seenAllowHardware shouldBe listOf(false)
	}
})
