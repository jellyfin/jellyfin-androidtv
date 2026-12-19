package org.jellyfin.androidtv.ui.browsing

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.operations.TvShowsApi
import java.util.UUID

class NextEpisodesTests : FunSpec({
	val seriesId = UUID(1, 0)
	val seasonId = UUID(2, 0)
	fun episodeId(number: Int) = UUID(3, number.toLong())

	suspend fun followingEpisodes(numbers: List<Int>, selected: Int): List<Int?> {
		val api = mockk<ApiClient>()
		coEvery { api.request(any(), any(), any(), any(), any()) } answers {
			val parameters = arg<Map<String, Any?>>(3)
			parameters["seasonId"].toString().replace("-", "") shouldBe seasonId.toString().replace("-", "")
			val startId = parameters["startItemId"].toString().replace("-", "")
			val items = numbers
				.dropWhile { episodeId(it).toString().replace("-", "") != startId }
				.drop(parameters["startIndex"]?.toString()?.toInt() ?: 0)
				.take(parameters["limit"]?.toString()?.toInt() ?: Int.MAX_VALUE)
			val jsonItems = items.joinToString(",") {
				"""{"Id":"${episodeId(it)}","IndexNumber":$it,"Type":"Episode"}"""
			}
			RawResponse("""{"Items":[$jsonItems],"TotalRecordCount":${items.size},"StartIndex":0}""".toByteArray(), 200, emptyMap())
		}
		val request = BrowsingUtils.createNextEpisodesRequest(seriesId, seasonId, episodeId(selected))
		return TvShowsApi(api).getEpisodes(request).content.items.map { it.indexNumber }
	}

	test("combined opening episode does not skip episode 18 after episode 17") {
		followingEpisodes(listOf(1) + (3..20), 17) shouldBe listOf(18, 19, 20)
	}

	test("combined opening episode continues with episode 3") {
		followingEpisodes(listOf(1, 3, 4), 1) shouldBe listOf(3, 4)
	}

	test("multiple combined episodes and numbering gaps do not skip available episodes") {
		followingEpisodes(listOf(1, 3, 4, 6, 9, 10), 6) shouldBe listOf(9, 10)
	}

	test("ordinary season still starts with the next episode") {
		followingEpisodes((1..6).toList(), 3) shouldBe listOf(4, 5, 6)
	}

	test("last episode has no following episodes") {
		followingEpisodes(listOf(1, 3, 4), 4) shouldBe emptyList()
	}

	test("next episodes row retains its twenty episode limit") {
		followingEpisodes((1..40).toList(), 3) shouldBe (4..23).toList()
	}
})
