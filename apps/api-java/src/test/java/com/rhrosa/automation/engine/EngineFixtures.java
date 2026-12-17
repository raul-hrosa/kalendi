package com.rhrosa.automation.engine;

import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Dados de teste da disponibilidade: um expediente comercial e um "agora" fixo. */
final class EngineFixtures {

	/** Quinta-feira, 10/12/2026, 09:00 em São Paulo. */
	static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
	static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

	private EngineFixtures() {
	}

	static BusinessHours businessHours() {
		List<TimeRange> weekday = List.of(TimeRange.of("08:00", "12:00"), TimeRange.of("13:00", "18:00"));
		Map<Weekday, List<TimeRange>> days = new EnumMap<>(Weekday.class);
		for (Weekday day : List.of(Weekday.MON, Weekday.TUE, Weekday.WED, Weekday.THU, Weekday.FRI)) {
			days.put(day, weekday);
		}
		return new BusinessHours(days);
	}

	static Availability.Rules rules() {
		return new Availability.Rules(businessHours(), 30, 120, 14, SAO_PAULO);
	}
}
