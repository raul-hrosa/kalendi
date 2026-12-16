package com.rhrosa.automation.engine;

import java.time.LocalTime;

/** Bloco de atendimento num dia: início e fim locais (HH:MM). */
public record TimeRange(LocalTime start, LocalTime end) {

	public static TimeRange of(String start, String end) {
		return new TimeRange(LocalTime.parse(start), LocalTime.parse(end));
	}
}
