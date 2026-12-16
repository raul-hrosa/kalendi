package com.rhrosa.automation.engine;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.Locale;

/** Datas no fuso da empresa. Datas locais são {@link LocalDate}; instantes são {@link Instant} (UTC). */
public final class Zones {

	private static final String[] SHORT_PT = { "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom" };
	private static final String[] LONG_PT = { "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira",
			"sexta-feira", "sábado", "domingo" };

	private Zones() {
	}

	/** Data e hora locais no fuso → instante UTC. */
	public static Instant toInstant(LocalDate date, LocalTime time, ZoneId zone) {
		return ZonedDateTime.of(date, time, zone).toInstant();
	}

	public static LocalDate localDate(Instant instant, ZoneId zone) {
		return instant.atZone(zone).toLocalDate();
	}

	public static LocalTime localTime(Instant instant, ZoneId zone) {
		return instant.atZone(zone).toLocalTime().withSecond(0).withNano(0);
	}

	/** "Sex, 11/12" */
	public static String formatDayShort(LocalDate date) {
		return "%s, %02d/%02d".formatted(SHORT_PT[date.getDayOfWeek().getValue() - 1], date.getDayOfMonth(),
				date.getMonthValue());
	}

	/** "sexta-feira 11/12/2026" */
	public static String formatDayLong(LocalDate date) {
		return "%s %02d/%02d/%d".formatted(LONG_PT[date.getDayOfWeek().getValue() - 1], date.getDayOfMonth(),
				date.getMonthValue(), date.getYear());
	}

	/** "HH:MM" no fuso */
	public static String formatTime(Instant instant, ZoneId zone) {
		return "%02d:%02d".formatted(instant.atZone(zone).getHour(), instant.atZone(zone).getMinute());
	}

	/** Nome do dia por extenso na língua do contrato (usado em mensagens). */
	static String weekdayName(LocalDate date) {
		return date.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.of("pt", "BR"));
	}
}
