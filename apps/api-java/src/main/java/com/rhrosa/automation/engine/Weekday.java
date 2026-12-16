package com.rhrosa.automation.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;

/** Dia da semana como o contrato escreve: mon..sun. */
public enum Weekday {
	MON("mon"), TUE("tue"), WED("wed"), THU("thu"), FRI("fri"), SAT("sat"), SUN("sun");

	private final String key;

	Weekday(String key) {
		this.key = key;
	}

	public String key() {
		return key;
	}

	public static Weekday of(LocalDate date) {
		DayOfWeek day = date.getDayOfWeek();
		return values()[day.getValue() - 1];
	}

	public static Weekday ofKey(String key) {
		for (Weekday day : values()) {
			if (day.key.equals(key)) {
				return day;
			}
		}
		throw new IllegalArgumentException("Dia da semana inválido: " + key);
	}
}
