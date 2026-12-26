package org.jellyfin.androidtv.auth.repository

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException

class ServerRedirectResolverTests : FunSpec({
	fun createResolver(handler: (String) -> Pair<Int, String?>): OkHttpServerRedirectResolver {
		val client = OkHttpClient.Builder()
			.followRedirects(false)
			.followSslRedirects(false)
			.addInterceptor(Interceptor { chain ->
				val request = chain.request()
				val (code, location) = handler(request.url.toString())
				Response.Builder()
					.request(request)
					.protocol(Protocol.HTTP_1_1)
					.code(code)
					.message("Test")
					.apply {
						if (location != null) header("Location", location)
					}
					.body("".toResponseBody("text/plain".toMediaType()))
					.build()
			})
			.build()

		return OkHttpServerRedirectResolver { client }
	}

	test("returns original address without redirectSourceAddress for direct server") {
		val resolver = createResolver { url ->
			when (url) {
				"https://jellyfin.example.com/System/Info/Public" -> 200 to null
				else -> 404 to null
			}
		}

		val result = resolver.resolve("https://jellyfin.example.com/")

		result shouldBe ResolvedServerAddress(
			resolvedAddress = "https://jellyfin.example.com",
			redirectSourceAddress = null,
		)
	}

	test("resolves 307 static redirect across host and port and preserves redirectSourceAddress") {
		val resolver = createResolver { url ->
			when (url) {
				"https://entry.example.com/System/Info/Public" -> 307 to "https://target.example.com:23376/"
				"https://target.example.com:23376/System/Info/Public" -> 200 to null
				else -> 404 to null
			}
		}

		val result = resolver.resolve("https://entry.example.com/")

		result shouldBe ResolvedServerAddress(
			resolvedAddress = "https://target.example.com:23376",
			redirectSourceAddress = "https://entry.example.com",
		)
	}

	test("resolves 307 redirect preserving subpath and System/Info/Public suffix") {
		val resolver = createResolver { url ->
			when (url) {
				"https://entry.example.com/System/Info/Public" ->
					307 to "https://target.example.com:23376/jellyfin/System/Info/Public"

				"https://target.example.com:23376/jellyfin/System/Info/Public" -> 200 to null
				else -> 404 to null
			}
		}

		val result = resolver.resolve("https://entry.example.com/")

		result shouldBe ResolvedServerAddress(
			resolvedAddress = "https://target.example.com:23376/jellyfin",
			redirectSourceAddress = "https://entry.example.com",
		)
	}

	test("falls back to root path 307 redirect and stops before Jellyfin /web/ redirect") {
		val resolver = createResolver { url ->
			when (url) {
				"https://entry.example.com/System/Info/Public" -> 404 to null
				"https://entry.example.com/" -> 307 to "https://target.example.com:23376/"
				"https://target.example.com:23376/" -> 302 to "web/index.html"
				else -> 404 to null
			}
		}

		val result = resolver.resolve("https://entry.example.com/")

		result shouldBe ResolvedServerAddress(
			resolvedAddress = "https://target.example.com:23376",
			redirectSourceAddress = "https://entry.example.com",
		)
	}

	test("resolves 308 permanent redirect without storing redirectSourceAddress") {
		val resolver = createResolver { url ->
			when (url) {
				"https://old.example.com/System/Info/Public" -> 308 to "https://new.example.com:8920/"
				"https://new.example.com:8920/System/Info/Public" -> 200 to null
				else -> 404 to null
			}
		}

		val result = resolver.resolve("https://old.example.com")

		result shouldBe ResolvedServerAddress(
			resolvedAddress = "https://new.example.com:8920",
			redirectSourceAddress = null,
		)
	}

	test("blocks insecure HTTPS to HTTP downgrade redirect") {
		val resolver = createResolver { url ->
			when (url) {
				"https://secure.example.com/System/Info/Public" -> 307 to "http://insecure.example.com:8096/"
				"https://secure.example.com/" -> 307 to "http://insecure.example.com:8096/"
				else -> 404 to null
			}
		}

		val result = resolver.resolve("https://secure.example.com/")

		result shouldBe ResolvedServerAddress(
			resolvedAddress = "https://secure.example.com/",
			redirectSourceAddress = null,
		)
	}

	test("stops safely on redirect loop") {
		val resolver = createResolver { url ->
			when (url) {
				"https://loop-a.example.com/System/Info/Public" -> 307 to "https://loop-b.example.com/"
				"https://loop-b.example.com/System/Info/Public" -> 307 to "https://loop-a.example.com/"
				"https://loop-a.example.com/" -> 307 to "https://loop-b.example.com/"
				"https://loop-b.example.com/" -> 307 to "https://loop-a.example.com/"
				else -> 404 to null
			}
		}

		val result = resolver.resolve("https://loop-a.example.com/")

		result shouldBe ResolvedServerAddress(
			resolvedAddress = "https://loop-a.example.com/",
			redirectSourceAddress = null,
		)
	}

	test("keeps resolved 307 target address when probing target fails with IOException") {
		val client = OkHttpClient.Builder()
			.followRedirects(false)
			.followSslRedirects(false)
			.addInterceptor(Interceptor { chain ->
				val request = chain.request()
				when (request.url.toString()) {
					"https://entry.example.com/System/Info/Public" -> Response.Builder()
						.request(request)
						.protocol(Protocol.HTTP_1_1)
						.code(307)
						.message("Temporary Redirect")
						.header("Location", "https://target.example.com:23484/System/Info/Public")
						.body("".toResponseBody("text/plain".toMediaType()))
						.build()

					else -> throw IOException("simulated target connection error")
				}
			})
			.build()

		val resolver = OkHttpServerRedirectResolver { client }
		val result = resolver.resolve("https://entry.example.com")

		result shouldBe ResolvedServerAddress(
			resolvedAddress = "https://target.example.com:23484",
			redirectSourceAddress = "https://entry.example.com",
		)
	}
})
