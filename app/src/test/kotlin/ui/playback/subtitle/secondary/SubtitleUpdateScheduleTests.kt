package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SubtitleUpdateSchedule.Update

class SubtitleUpdateScheduleTests : FunSpec({
	test("next schedules the update at the next boundary") {
		SubtitleUpdateSchedule.next(positionMs = 4_000, nextBoundaryMs = 5_000, speed = 1f) shouldBe Update(1_000, 5_000)
	}

	test("next scales the delay by the playback speed") {
		SubtitleUpdateSchedule.next(positionMs = 4_000, nextBoundaryMs = 5_000, speed = 2f) shouldBe Update(500, 5_000)
		SubtitleUpdateSchedule.next(positionMs = 4_000, nextBoundaryMs = 5_000, speed = 0.5f) shouldBe Update(2_000, 5_000)
	}

	test("next waits at least the minimum delay and keeps the boundary") {
		SubtitleUpdateSchedule.next(positionMs = 4_995, nextBoundaryMs = 5_000, speed = 1f) shouldBe
			Update(SubtitleUpdateSchedule.MIN_DELAY_MS, 5_000)
	}

	test("next caps the delay at the maximum and drops the boundary it doesn't reach") {
		val update = SubtitleUpdateSchedule.next(positionMs = 0, nextBoundaryMs = 60_000, speed = 1f)

		update.delayMs shouldBe SubtitleUpdateSchedule.MAX_DELAY_MS
		update.boundaryMs.shouldBeNull()
	}

	test("positionFor uses the boundary when the player reports a position just before it") {
		SubtitleUpdateSchedule.positionFor(playerPositionMs = 4_995, boundaryMs = 5_000) shouldBe 5_000
		SubtitleUpdateSchedule.positionFor(playerPositionMs = 4_999, boundaryMs = 5_000) shouldBe 5_000
	}

	test("positionFor uses the boundary up to the tolerance before it") {
		val boundaryMs = 5_000L
		val earliest = boundaryMs - SubtitleUpdateSchedule.BOUNDARY_TOLERANCE_MS

		SubtitleUpdateSchedule.positionFor(earliest, boundaryMs) shouldBe boundaryMs
		SubtitleUpdateSchedule.positionFor(earliest - 1, boundaryMs) shouldBe earliest - 1
	}

	test("positionFor uses the player position at or after the boundary") {
		SubtitleUpdateSchedule.positionFor(playerPositionMs = 5_000, boundaryMs = 5_000) shouldBe 5_000
		SubtitleUpdateSchedule.positionFor(playerPositionMs = 5_010, boundaryMs = 5_000) shouldBe 5_010
	}

	test("positionFor uses the player position for updates not scheduled for a boundary") {
		SubtitleUpdateSchedule.positionFor(playerPositionMs = 4_995, boundaryMs = null) shouldBe 4_995
	}

	test("a scheduled update shows the next cue when the player reports a position just before it starts") {
		val timeline = SubtitleCueTimeline(
			listOf(
				SubtitleCueTimeline.Entry(1_000, 4_000, listOf("first")),
				SubtitleCueTimeline.Entry(5_000, 6_000, listOf("second")),
			)
		)

		// Update at 4 s, shown until the cue at 5 s starts
		val update = SubtitleUpdateSchedule.next(4_000, timeline.nextBoundaryAfter(4_000)!!, speed = 1f)
		update shouldBe Update(1_000, 5_000)

		// The update runs, but the player still reports a position 5 ms before the cue starts
		timeline.cuesAt(4_995).shouldBeEmpty()
		timeline.cuesAt(SubtitleUpdateSchedule.positionFor(4_995, update.boundaryMs)) shouldContainExactly listOf("second")
	}
})
