package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

private fun entry(startMs: Long, endMs: Long, vararg cues: String) = SubtitleCueTimeline.Entry(startMs, endMs, cues.toList())

class SubtitleCueTimelineTests : FunSpec({
	val timeline = SubtitleCueTimeline(
		listOf(
			entry(1_000, 2_000, "first"),
			entry(3_000, 4_000, "second"),
			entry(4_000, 5_000, "third"),
		)
	)

	test("cuesAt returns nothing before the first cue") {
		timeline.cuesAt(0).shouldBeEmpty()
		timeline.cuesAt(999).shouldBeEmpty()
	}

	test("cuesAt includes the start time and excludes the end time") {
		timeline.cuesAt(1_000) shouldContainExactly listOf("first")
		timeline.cuesAt(1_999) shouldContainExactly listOf("first")
		timeline.cuesAt(2_000).shouldBeEmpty()
	}

	test("cuesAt returns nothing in a gap between cues") {
		timeline.cuesAt(2_500).shouldBeEmpty()
	}

	test("cuesAt switches directly between cues that touch") {
		timeline.cuesAt(3_999) shouldContainExactly listOf("second")
		timeline.cuesAt(4_000) shouldContainExactly listOf("third")
	}

	test("cuesAt returns nothing after the last cue") {
		timeline.cuesAt(5_000).shouldBeEmpty()
		timeline.cuesAt(100_000).shouldBeEmpty()
	}

	test("cuesAt returns every cue of an entry") {
		val multiline = SubtitleCueTimeline(listOf(entry(0, 1_000, "line 1", "line 2")))

		multiline.cuesAt(500) shouldContainExactly listOf("line 1", "line 2")
	}

	test("cuesAt returns overlapping cues in start order") {
		val overlapping = SubtitleCueTimeline(
			listOf(
				entry(2_000, 3_000, "short"),
				entry(0, 10_000, "long"),
				entry(2_500, 4_000, "later"),
			)
		)

		overlapping.cuesAt(1_000) shouldContainExactly listOf("long")
		overlapping.cuesAt(2_000) shouldContainExactly listOf("long", "short")
		overlapping.cuesAt(2_700) shouldContainExactly listOf("long", "short", "later")
		overlapping.cuesAt(3_500) shouldContainExactly listOf("long", "later")
		overlapping.cuesAt(5_000) shouldContainExactly listOf("long")
	}

	test("cuesAt sorts entries that are given out of order") {
		val unsorted = SubtitleCueTimeline(listOf(entry(3_000, 4_000, "second"), entry(1_000, 2_000, "first")))

		unsorted.cuesAt(1_500) shouldContainExactly listOf("first")
		unsorted.cuesAt(3_500) shouldContainExactly listOf("second")
	}

	test("Entries that end before or when they start are ignored") {
		val invalid = SubtitleCueTimeline(listOf(entry(1_000, 1_000, "empty"), entry(2_000, 1_500, "backwards")))

		invalid.isEmpty shouldBe true
		invalid.cuesAt(1_000).shouldBeEmpty()
		invalid.cuesAt(1_700).shouldBeEmpty()
		invalid.nextBoundaryAfter(0).shouldBeNull()
	}

	test("nextBoundaryAfter returns the next start or end time") {
		timeline.nextBoundaryAfter(0) shouldBe 1_000
		timeline.nextBoundaryAfter(1_000) shouldBe 2_000
		timeline.nextBoundaryAfter(1_500) shouldBe 2_000
		timeline.nextBoundaryAfter(2_000) shouldBe 3_000
		timeline.nextBoundaryAfter(3_000) shouldBe 4_000
		timeline.nextBoundaryAfter(4_000) shouldBe 5_000
	}

	test("nextBoundaryAfter returns null after the last cue ends") {
		timeline.nextBoundaryAfter(5_000).shouldBeNull()
		timeline.nextBoundaryAfter(100_000).shouldBeNull()
	}

	test("nextBoundaryAfter includes the ends of overlapping cues") {
		val overlapping = SubtitleCueTimeline(listOf(entry(0, 10_000, "long"), entry(2_000, 3_000, "short")))

		overlapping.nextBoundaryAfter(0) shouldBe 2_000
		overlapping.nextBoundaryAfter(2_000) shouldBe 3_000
		overlapping.nextBoundaryAfter(3_000) shouldBe 10_000
	}

	test("An empty timeline has no cues and no boundaries") {
		val empty = SubtitleCueTimeline<String>(emptyList())

		empty.isEmpty shouldBe true
		empty.cuesAt(0).shouldBeEmpty()
		empty.nextBoundaryAfter(0).shouldBeNull()
	}

	test("A positive time offset shows the cues later") {
		val delayed = SubtitleCueTimeline(listOf(entry(1_000, 2_000, "first")), timeOffsetMs = 500)

		delayed.cuesAt(1_499).shouldBeEmpty()
		delayed.cuesAt(1_500) shouldContainExactly listOf("first")
		delayed.cuesAt(2_499) shouldContainExactly listOf("first")
		delayed.cuesAt(2_500).shouldBeEmpty()
		delayed.nextBoundaryAfter(0) shouldBe 1_500
		delayed.nextBoundaryAfter(1_500) shouldBe 2_500
	}

	test("A negative time offset shows the cues earlier") {
		val early = SubtitleCueTimeline(listOf(entry(1_000, 2_000, "first")), timeOffsetMs = -500)

		early.cuesAt(500) shouldContainExactly listOf("first")
		early.cuesAt(1_500).shouldBeEmpty()
		early.nextBoundaryAfter(0) shouldBe 500
	}

	test("Lookups stay correct across many cues") {
		val many = SubtitleCueTimeline((0 until 1_000).map { entry(it * 2_000L, it * 2_000L + 1_500, "cue $it") })

		many.cuesAt(1_234_000) shouldContainExactly listOf("cue 617")
		many.cuesAt(1_235_600).shouldBeEmpty()
		many.nextBoundaryAfter(1_235_600) shouldBe 1_236_000
	}
})
