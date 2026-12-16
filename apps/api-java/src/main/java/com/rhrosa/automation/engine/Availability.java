package com.rhrosa.automation.engine;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Regras e cálculo de horários livres (spec 6). Puro: sem banco, sem relógio, sem Spring. */
public final class Availability {

	private Availability() {
	}

	/** Regras de agenda da empresa (TenantSettings + Tenant.timezone). */
	public record Rules(BusinessHours businessHours, int slotIntervalMinutes, int minLeadMinutes,
			int bookingHorizonDays, ZoneId timezone) {
	}

	/** Agendamento não cancelado que ocupa a agenda: [start, end). */
	public record Busy(Instant start, Instant end) {
	}

	public record Range(Instant from, Instant to) {
	}

	/**
	 * Horários de início livres num dia local (spec 6, passos 1 a 5). Uma consulta nunca atravessa o fim de um
	 * bloco (por exemplo, o almoço).
	 */
	public static List<Instant> slotsForDay(Rules rules, LocalDate date, int durationMinutes, Instant now,
			List<Busy> busy) {
		Instant earliest = now.plus(Duration.ofMinutes(rules.minLeadMinutes()));
		List<Instant> slots = new ArrayList<>();
		for (TimeRange block : rules.businessHours().blocks(Weekday.of(date))) {
			int end = minutes(block.end());
			for (int t = minutes(block.start()); t + durationMinutes <= end; t += rules.slotIntervalMinutes()) {
				Instant start = Zones.toInstant(date, LocalTime.of(t / 60, t % 60), rules.timezone());
				if (start.isBefore(earliest)) {
					continue;
				}
				Instant finish = start.plus(Duration.ofMinutes(durationMinutes));
				boolean overlaps = busy.stream().anyMatch(b -> start.isBefore(b.end()) && b.start().isBefore(finish));
				if (!overlaps) {
					slots.add(start);
				}
			}
		}
		return slots;
	}

	/** Dias locais com pelo menos um horário livre, de hoje até o horizonte (spec 6, passo 6). */
	public static List<LocalDate> availableDays(Rules rules, int durationMinutes, Instant now, List<Busy> busy,
			int maxDays) {
		LocalDate today = Zones.localDate(now, rules.timezone());
		List<LocalDate> days = new ArrayList<>();
		for (int i = 0; i < rules.bookingHorizonDays() && days.size() < maxDays; i++) {
			LocalDate day = today.plusDays(i);
			if (!slotsForDay(rules, day, durationMinutes, now, busy).isEmpty()) {
				days.add(day);
			}
		}
		return days;
	}

	/** Intervalo UTC que cobre o horizonte de agendamento, para buscar os ocupados de uma vez. */
	public static Range horizonRange(Rules rules, Instant now) {
		LocalDate today = Zones.localDate(now, rules.timezone());
		return new Range(Zones.toInstant(today, LocalTime.MIDNIGHT, rules.timezone()),
				Zones.toInstant(today.plusDays(rules.bookingHorizonDays() + 1L), LocalTime.MIDNIGHT,
						rules.timezone()));
	}

	private static int minutes(LocalTime time) {
		return time.getHour() * 60 + time.getMinute();
	}
}
