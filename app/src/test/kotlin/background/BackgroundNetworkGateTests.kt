package org.jellyfin.androidtv.background

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BackgroundNetworkGateTests : FunSpec({
	test("quiet HTTP requests fail locally without reaching a server") {
		MockWebServer().use { server ->
			server.start()
			val gate = BackgroundNetworkGate(BackgroundActivityPolicy(true) { 0 })
			val request = Request.Builder().url(server.url("/Items/Resume")).build()
			(runCatching { gate.client.newCall(request).execute() }.exceptionOrNull() is IOException) shouldBe true
			server.requestCount shouldBe 0
		}
	}
	test("active access works and requests fail after the background deadline") {
		MockWebServer().use { server ->
			server.enqueue(MockResponse().setBody("ok"))
			var time = 0L
			val policy = BackgroundActivityPolicy(true) { time }
			val gate = BackgroundNetworkGate(policy)
			val request = Request.Builder().url(server.url("/Items")).build()
			policy.activate()
			gate.client.newCall(request).execute().use { it.body.string() shouldBe "ok" }
			policy.beginStopping()
			time = 60_000
			gate.cancelConnections()
			repeat(3) { (runCatching { gate.client.newCall(request).execute() }.exceptionOrNull() is IOException) shouldBe true }
			server.requestCount shouldBe 1
		}
	}
	test("quiet WebSocket handshakes fail without reaching a server") {
		MockWebServer().use { server ->
			server.start()
			val gate = BackgroundNetworkGate(BackgroundActivityPolicy(true) { 0 })
			val failed = CountDownLatch(1)
			val socket = gate.client.newWebSocket(Request.Builder().url(server.url("/socket")).build(), object : WebSocketListener() {
				override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { failed.countDown() }
			})
			failed.await(5, TimeUnit.SECONDS) shouldBe true
			server.requestCount shouldBe 0
			socket.cancel()
		}
	}
	test("background grace allows HTTP but rejects new WebSocket handshakes") {
		MockWebServer().use { server ->
			server.enqueue(MockResponse().setBody("ok"))
			val policy = BackgroundActivityPolicy(true) { 0L }.apply { activate() }
			val gate = BackgroundNetworkGate(policy)
			policy.beginStopping()
			val failed = CountDownLatch(1)
			gate.client.newWebSocket(Request.Builder().url(server.url("/socket")).build(), object : WebSocketListener() {
				override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { failed.countDown() }
			})
			failed.await(5, TimeUnit.SECONDS) shouldBe true
			gate.client.newCall(Request.Builder().url(server.url("/Items")).build()).execute().use {
				it.body.string() shouldBe "ok"
			}
			server.requestCount shouldBe 1
		}
	}
	test("entering quiet closes an already upgraded WebSocket") {
		MockWebServer().use { server ->
			server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {}))
			var time = 0L
			val policy = BackgroundActivityPolicy(true) { time }
			policy.activate()
			val gate = BackgroundNetworkGate(policy)
			val opened = CountDownLatch(1)
			val failed = CountDownLatch(1)
			val socket = gate.client.newWebSocket(Request.Builder().url(server.url("/socket")).build(), object : WebSocketListener() {
				override fun onOpen(webSocket: WebSocket, response: Response) { opened.countDown() }
				override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { failed.countDown() }
			})
			opened.await(5, TimeUnit.SECONDS) shouldBe true
			policy.beginStopping()
			gate.cancelWebSockets()
			failed.await(5, TimeUnit.SECONDS) shouldBe true
			server.requestCount shouldBe 1
			socket.cancel()
		}
	}
	test("redirects cannot send another request after the deadline even if the timer is delayed") {
		MockWebServer().use { server ->
			var time = 0L
			val policy = BackgroundActivityPolicy(true) { time }
			policy.activate()
			policy.beginStopping()
			val gate = BackgroundNetworkGate(policy)
			server.dispatcher = object : Dispatcher() {
				override fun dispatch(request: RecordedRequest): MockResponse {
					time = 60_000
					return MockResponse().setResponseCode(302).setHeader("Location", "/after-deadline")
				}
			}
			server.start()
			val error = runCatching {
				gate.client.newCall(Request.Builder().url(server.url("/before-deadline")).build()).execute()
			}.exceptionOrNull()
			(error is IOException) shouldBe true
			server.requestCount shouldBe 1
		}
	}
	test("cutoff evicts idle connections without cancelling an immediate foreground return") {
		MockWebServer().use { server ->
			server.enqueue(MockResponse().setBody("before"))
			server.enqueue(MockResponse().setBody("after"))
			var time = 0L
			val policy = BackgroundActivityPolicy(true) { time }
			val gate = BackgroundNetworkGate(policy)
			val request = Request.Builder().url(server.url("/Items")).build()
			policy.activate()
			gate.client.newCall(request).execute().use { it.body.string() shouldBe "before" }
			gate.client.connectionPool.idleConnectionCount() shouldBe 1
			policy.beginStopping()
			time = 60_000
			gate.cancelConnections()
			val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
			while (gate.client.connectionPool.idleConnectionCount() != 0 && System.nanoTime() < deadline) {
				Thread.sleep(10)
			}
			gate.client.connectionPool.idleConnectionCount() shouldBe 0
			policy.activate()
			policy.beginStopping()
			time = 120_000
			gate.cancelConnections()
			policy.activate()
			gate.client.newCall(request).execute().use { it.body.string() shouldBe "after" }
			server.requestCount shouldBe 2
		}
	}
})
