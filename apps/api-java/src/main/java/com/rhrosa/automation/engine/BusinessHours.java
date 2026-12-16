package com.rhrosa.automation.engine;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Horário de funcionamento: blocos de atendimento por dia da semana (dia sem blocos = fechado). */
public record BusinessHours(Map<Weekday, List<TimeRange>> days) {

	public BusinessHours {
		EnumMap<Weekday, List<TimeRange>> all = new EnumMap<>(Weekday.class);
		for (Weekday day : Weekday.values()) {
			all.put(day, List.copyOf(days.getOrDefault(day, List.of())));
		}
		days = java.util.Collections.unmodifiableMap(all);
	}

	public List<TimeRange> blocks(Weekday day) {
		return days.get(day);
	}
}
