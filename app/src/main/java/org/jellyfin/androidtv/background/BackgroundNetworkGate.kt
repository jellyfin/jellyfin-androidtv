package org.jellyfin.androidtv.background

import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.Collections
import java.util.WeakHashMap

/** One transport boundary for SDK requests, images, media and WebSocket upgrades. */
class BackgroundNetworkGate(private val policy: BackgroundActivityPolicy) : Interceptor {
	// Upgraded WebSockets leave the dispatcher; retain their Call until cutoff too.
	private val calls = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Call, Boolean>()))
	val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(this).addNetworkInterceptor(this).build()

	override fun intercept(chain: Interceptor.Chain): Response {
		calls.add(chain.call())
		if (
			policy.enabled && !policy.allowsForegroundWork() &&
			chain.request().header("Upgrade")?.equals("websocket", true) == true
		) {
			throw IOException("Background WebSocket activity is disabled")
		}
		if (!policy.allowsNetwork()) throw IOException("Background activity is disabled")
		return chain.proceed(chain.request())
	}

	fun cancelWebSockets() {
		val sockets = synchronized(calls) {
			calls.filter { it.request().header("Upgrade")?.equals("websocket", true) == true }
				.also { calls.removeAll(it.toSet()) }
		}
		if (sockets.isNotEmpty()) {
			// Lifecycle callbacks run on the main thread, where closing TLS sockets triggers StrictMode.
			client.dispatcher.executorService.execute { sockets.forEach { it.cancel() } }
		}
	}

	fun cancelConnections() {
		val active = buildSet {
			addAll(client.dispatcher.queuedCalls())
			addAll(client.dispatcher.runningCalls())
			synchronized(calls) {
				addAll(calls)
				calls.clear()
			}
		}
		client.dispatcher.executorService.execute {
			active.forEach { it.cancel() }
			if (!policy.allowsNetwork()) client.connectionPool.evictAll()
		}
	}
}
