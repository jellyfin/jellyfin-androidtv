package org.jellyfin.androidtv.integration

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.core.context.GlobalContext
import org.koin.dsl.module

class LeanbackChannelWorkerTests : FunSpec({
	lateinit var context: Context
	lateinit var contentResolver: ContentResolver
	lateinit var api: ApiClient
	lateinit var sessionRepository: SessionRepository
	lateinit var userPreferences: UserPreferences
	lateinit var worker: LeanbackChannelWorker

	beforeTest {
		mockkStatic(Uri::class)
		every { Uri.parse(any()) } returns mockk(relaxed = true)
		mockkObject(AndroidVersion)
		every { AndroidVersion.sdkInt } returns Build.VERSION_CODES.O

		val packageManager = mockk<PackageManager> {
			every { hasSystemFeature(PackageManager.FEATURE_LEANBACK) } returns true
			every { resolveContentProvider(TvContractCompat.AUTHORITY, 0) } returns mockk()
		}
		val editor = mockk<SharedPreferences.Editor>(relaxed = true)
		val prefs = mockk<SharedPreferences> {
			every { all } returns emptyMap<String, Any>()
			every { edit() } returns editor
		}
		contentResolver = mockk(relaxed = true)
		context = mockk(relaxed = true) {
			every { this@mockk.packageManager } returns packageManager
			every { this@mockk.contentResolver } returns contentResolver
			every { getSharedPreferences(any(), any()) } returns prefs
		}
		api = mockk(relaxed = true) {
			every { baseUrl } returns null
			every { accessToken } returns null
		}
		sessionRepository = mockk(relaxed = true)
		userPreferences = mockk(relaxed = true)

		GlobalContext.startKoin {
			modules(
				module {
					single { api }
					single { sessionRepository }
					single { userPreferences }
				}
			)
		}

		worker = LeanbackChannelWorker(context, mockk<WorkerParameters>(relaxed = true))
	}

	afterTest {
		GlobalContext.stopKoin()
		unmockkObject(AndroidVersion)
		unmockkStatic(Uri::class)
	}

	test("doWork clears channels without restoring session or touching api when tvProviderEnabled is false") {
		every { userPreferences[UserPreferences.tvProviderEnabled] } returns false

		worker.doWork() shouldBe ListenableWorker.Result.success()

		verify(exactly = 2) { contentResolver.delete(any(), null, null) }
		coVerify(exactly = 0) { sessionRepository.restoreSession(any()) }
		verify(exactly = 0) { api.baseUrl }
		verify(exactly = 0) { api.accessToken }
	}

	test("doWork restores session before checking api usability and retries if still unusable") {
		every { userPreferences[UserPreferences.tvProviderEnabled] } returns true

		worker.doWork() shouldBe ListenableWorker.Result.retry()

		coVerifyOrder {
			api.baseUrl
			sessionRepository.restoreSession(destroyOnly = false)
			api.baseUrl
		}
	}
})
