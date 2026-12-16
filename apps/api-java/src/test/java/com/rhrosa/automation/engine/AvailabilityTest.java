package com.rhrosa.automation.engine;

import static com.rhrosa.automation.engine.EngineFixtures.NOW;
import static com.rhrosa.automation.engine.EngineFixtures.SAO_PAULO;
import static com.rhrosa.automation.engine.EngineFixtures.rules;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.rhrosa.automation.engine.Availability.Busy;

class AvailabilityTest {

	private static List<String> times(List<Instant> slots) {
		return slots.stream().map(s -> Zones.formatTime(s, SAO_PAULO)).toList();
	}

	@Test
	void convertsSaoPauloLocalTimeToUtc() {
		assertThat(Zones.toInstant(LocalDate.parse("2026-12-11"), LocalTime.of(10, 30), SAO_PAULO))
				.isEqualTo(Instant.parse("2026-12-11T13:30:00Z"));
	}

	@Test
	void respectsDaylightSavingInOtherZones() {
		ZoneId ny = ZoneId.of("America/New_York");
		assertThat(Zones.toInstant(LocalDate.parse("2026-07-01"), LocalTime.of(9, 0), ny))
				.isEqualTo(Instant.parse("2026-07-01T13:00:00Z"));
		assertThat(Zones.toInstant(LocalDate.parse("2026-12-01"), LocalTime.of(9, 0), ny))
				.isEqualTo(Instant.parse("2026-12-01T14:00:00Z"));
	}

	@Test
	void aFortyMinuteVisitNeverCrossesLunch() {
		List<String> slots = times(Availability.slotsForDay(rules(), LocalDate.parse("2026-12-11"), 40, NOW, List.of()));
		assertThat(slots).contains("11:00", "13:00").doesNotContain("11:30");
		assertThat(slots.get(slots.size() - 1)).isEqualTo("17:00");
	}

	@Test
	void respectsTheMinimumLeadOfTwoHours() {
		// Agora são 09:00: o primeiro horário de hoje é 11:00.
		assertThat(times(Availability.slotsForDay(rules(), LocalDate.parse("2026-12-10"), 30, NOW, List.of())).get(0))
				.isEqualTo("11:00");
	}

	@Test
	void dropsSlotsOverlappingBusyIntervals() {
		LocalDate day = LocalDate.parse("2026-12-11");
		List<Busy> busy = List.of(new Busy(Zones.toInstant(day, LocalTime.of(10, 0), SAO_PAULO),
				Zones.toInstant(day, LocalTime.of(10, 40), SAO_PAULO)));
		List<String> slots = times(Availability.slotsForDay(rules(), day, 40, NOW, busy));
		assertThat(slots).doesNotContain("09:30", "10:00", "10:30").contains("09:00", "11:00");
	}

	@Test
	void aSlotTouchingABusyIntervalIsFree() {
		LocalDate day = LocalDate.parse("2026-12-11");
		List<Busy> busy = List.of(new Busy(Zones.toInstant(day, LocalTime.of(10, 0), SAO_PAULO),
				Zones.toInstant(day, LocalTime.of(10, 30), SAO_PAULO)));
		List<String> slots = times(Availability.slotsForDay(rules(), day, 30, NOW, busy));
		assertThat(slots).contains("09:30", "10:30").doesNotContain("10:00");
	}

	@Test
	void aClosedDayHasNoSlots() {
		assertThat(Availability.slotsForDay(rules(), LocalDate.parse("2026-12-12"), 30, NOW, List.of())).isEmpty();
	}

	@Test
	void skipsWeekendsAndLimitsToTenDays() {
		List<LocalDate> days = Availability.availableDays(rules(), 40, NOW, List.of(), 10);
		assertThat(days.subList(0, 3)).containsExactly(LocalDate.parse("2026-12-10"), LocalDate.parse("2026-12-11"),
				LocalDate.parse("2026-12-14"));
		assertThat(days).doesNotContain(LocalDate.parse("2026-12-12")).hasSize(10);
	}

	@Test
	void doesNotOfferTodayWhenBusinessHoursAreOver() {
		Instant late = Instant.parse("2026-12-10T20:30:00Z"); // 17:30 local
		assertThat(Availability.availableDays(rules(), 30, late, List.of(), 10).get(0))
				.isEqualTo(LocalDate.parse("2026-12-11"));
	}

	@Test
	void horizonRangeCoversFromTodayToTheEndOfTheHorizon() {
		Availability.Range r = Availability.horizonRange(rules(), NOW);
		assertThat(r.from()).isEqualTo(Instant.parse("2026-12-10T03:00:00Z"));
		assertThat(r.to()).isEqualTo(Instant.parse("2026-12-25T03:00:00Z"));
	}
}
