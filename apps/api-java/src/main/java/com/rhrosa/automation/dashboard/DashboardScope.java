package com.rhrosa.automation.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.engine.Vocabulary;
import com.rhrosa.automation.engine.Zones;

/** Período e dados da empresa usados por todas as métricas de uma requisição. */
record DashboardScope(ZoneId timezone, Vocabulary vocabulary, DashboardPeriod period, Instant from, Instant to) {

	static DashboardScope of(ZoneId timezone, Vocabulary vocabulary, DashboardPeriod period, Instant now) {
		return new DashboardScope(timezone, vocabulary, period, period.from(now), now);
	}

	String fromIso() {
		return Iso.format(from);
	}

	String toIso() {
		return Iso.format(to);
	}

	/** Dias locais do período, do primeiro ao último (para séries sem buracos). */
	List<LocalDate> days() {
		LocalDate last = Zones.localDate(to, timezone);
		List<LocalDate> days = new ArrayList<>();
		for (LocalDate d = Zones.localDate(from, timezone); !d.isAfter(last); d = d.plusDays(1)) {
			days.add(d);
		}
		return days;
	}
}
