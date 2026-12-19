package org.jellyfin.androidtv.integration

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.net.Uri
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.common.util.concurrent.ListenableFuture
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

private fun completedOperation(): Operation {
	val future = object : ListenableFuture<Operation.State.SUCCESS> {
		override fun addListener(listener: Runnable, executor: Executor) = executor.execute(listener)
		override fun cancel(mayInterruptIfRunning: Boolean) = false
		override fun isCancelled() = false
		override fun isDone() = true
		override fun get() = Operation.SUCCESS
		override fun get(timeout: Long, unit: TimeUnit) = Operation.SUCCESS
	}
	return mockk<Operation> {
		every { result } returns future
	}
}

private fun createWorker(
	enabledValues: List<Boolean>,
	workManager: WorkManager,
	contentResolver: ContentResolver = mockk(relaxed = true),
	editor: SharedPreferences.Editor = mockk(relaxed = true) { every { clear() } returns this },
): LeanbackChannelWorker {
	mockkObject(AndroidVersion)
	every { AndroidVersion.isAtLeastO } returns true
	mockkStatic(Uri::class)
	every { Uri.parse(any()) } returns mockk(relaxed = true)

	val userPreferences = mockk<UserPreferences> {
		every { get(UserPreferences.tvProviderEnabled) } returnsMany enabledValues
	}
	val prefs = mockk<SharedPreferences> {
		every { all } returns mapOf("latest_media" to "content://android.media.tv/channel/1")
		every { edit() } returns editor
	}
	val packageManager = mockk<PackageManager> {
		every { hasSystemFeature(PackageManager.FEATURE_LEANBACK) } returns true
		every { resolveContentProvider(any<String>(), any<Int>()) } returns ProviderInfo()
	}
	val context = mockk<Context> {
		every { this@mockk.packageManager } returns packageManager
		every { this@mockk.contentResolver } returns contentResolver
		every { getSharedPreferences(any(), any()) } returns prefs
	}

	startKoin {
		modules(module {
			single { mockk<ApiClient>(relaxed = true) }
			single { userPreferences }
			single { mockk<UserViewsRepository>(relaxed = true) }
			single { mockk<ImageHelper>(relaxed = true) }
			single { workManager }
		})
	}

	return LeanbackChannelWorker(context, mockk<WorkerParameters>(relaxed = true))
}

class LeanbackChannelWorkerTests : FunSpec({
	afterEach {
		stopKoin()
		unmockkObject(AndroidVersion)
		unmockkStatic(Uri::class)
	}

	test("sync enables periodic work and cancels pending one-time work") {
		val workManager = mockk<WorkManager> {
			every { cancelUniqueWork(any()) } returns completedOperation()
			every { enqueueUniquePeriodicWork(any(), any(), any()) } returns completedOperation()
		}

		LeanbackChannelWorker.sync(workManager, enabled = true)

		verify(exactly = 1) { workManager.cancelUniqueWork("LeanbackChannelOneTimeUpdateRequest") }
		verify(exactly = 1) {
			workManager.enqueueUniquePeriodicWork(
				"LeanbackChannelPeriodicUpdateRequest",
				ExistingPeriodicWorkPolicy.UPDATE,
				any(),
			)
		}
	}

	test("sync disables periodic work and schedules one-time cleanup") {
		val workManager = mockk<WorkManager> {
			every { cancelUniqueWork(any()) } returns completedOperation()
			every { enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>()) } returns completedOperation()
		}

		LeanbackChannelWorker.sync(workManager, enabled = false)

		verify(exactly = 1) { workManager.cancelUniqueWork("LeanbackChannelPeriodicUpdateRequest") }
		verify(exactly = 1) {
			workManager.enqueueUniqueWork(
				"LeanbackChannelOneTimeUpdateRequest",
				ExistingWorkPolicy.REPLACE,
				any<OneTimeWorkRequest>(),
			)
		}
	}

	test("doWork clears channels and cancels periodic work when disabled even if deletes fail") {
		val workManager = mockk<WorkManager> {
			every { cancelUniqueWork(any()) } returns completedOperation()
		}
		val contentResolver = mockk<ContentResolver> {
			every { delete(any(), any(), any()) } throws IllegalArgumentException("unsupported uri")
		}
		val editor = mockk<SharedPreferences.Editor>(relaxed = true) {
			every { clear() } returns this
		}

		val result = createWorker(listOf(false, false), workManager, contentResolver, editor).doWork()

		result shouldBe ListenableWorker.Result.success()
		verify(exactly = 3) { contentResolver.delete(any(), null, null) }
		verify(exactly = 1) { editor.clear() }
		verify(exactly = 1) { workManager.cancelUniqueWork("LeanbackChannelPeriodicUpdateRequest") }
	}

	test("doWork skips periodic self-cancellation if re-enabled before cleanup finishes") {
		val workManager = mockk<WorkManager> {
			every { cancelUniqueWork(any()) } returns completedOperation()
		}

		val result = createWorker(listOf(false, true), workManager).doWork()

		result shouldBe ListenableWorker.Result.success()
		verify(exactly = 0) { workManager.cancelUniqueWork(any()) }
	}
})
