package com.rhrosa.automation.appointments;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.engine.Zones;

/**
 * Filtros da lista de agendamentos. {@code from}/{@code to}: data local (YYYY-MM-DD, no fuso da empresa; o dia
 * inteiro) ou data e hora ISO. {@code status}: vários, separados por vírgula. Padrão: de hoje a 30 dias, até 200.
 */
record AppointmentQuery(String from, String to, List<AppointmentStatus> statuses, Boolean paid, int limit) {

	private static final Pattern LOCAL_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
	static final int DEFAULT_LIMIT = 200;
	static final int MAX_LIMIT = 500;

	/** Lê os parâmetros crus da URL e acusa todos os que estiverem errados de uma vez. */
	static AppointmentQuery parse(String from, String to, String status, String paid, String limit) {
		FieldErrors errors = new FieldErrors();
		checkBound("from", from, errors);
		checkBound("to", to, errors);
		List<AppointmentStatus> statuses = List.of();
		if (status != null && !status.isBlank()) {
			try {
				statuses = Arrays.stream(status.split(",")).map(String::trim).map(AppointmentStatus::valueOf).toList();
			}
			catch (IllegalArgumentException e) {
				errors.add("status", "Status inválido");
			}
		}
		Boolean paidFlag = null;
		if (paid != null) {
			if (paid.equals("true") || paid.equals("false")) {
				paidFlag = Boolean.valueOf(paid);
			}
			else {
				errors.add("paid", "Use true ou false");
			}
		}
		int max = DEFAULT_LIMIT;
		if (limit != null) {
			try {
				max = Integer.parseInt(limit);
				if (max < 1 || max > MAX_LIMIT) {
					errors.add("limit", "Use de 1 a " + MAX_LIMIT);
				}
			}
			catch (NumberFormatException e) {
				errors.add("limit", "Use um número inteiro");
			}
		}
		errors.throwIfAny();
		return new AppointmentQuery(blankToNull(from), blankToNull(to), statuses, paidFlag, max);
	}

	/** Os status pedidos, ou todos quando o filtro não foi dado. */
	List<AppointmentStatus> statusesOrAll() {
		return statuses.isEmpty() ? List.of(AppointmentStatus.values()) : statuses;
	}

	/** Início (ou fim, exclusivo) do limite: um dia local vira a meia-noite no fuso da empresa. */
	static Instant bound(String value, ZoneId zone, boolean end) {
		if (LOCAL_DATE.matcher(value).matches()) {
			LocalDate day = LocalDate.parse(value);
			return Zones.toInstant(end ? day.plusDays(1) : day, LocalTime.MIDNIGHT, zone);
		}
		return OffsetDateTime.parse(value).toInstant();
	}

	private static void checkBound(String name, String value, FieldErrors errors) {
		if (value == null || value.isBlank()) {
			return;
		}
		try {
			bound(value, ZoneId.of("UTC"), false);
		}
		catch (DateTimeException e) {
			errors.add(name, "Use uma data (YYYY-MM-DD) ou data e hora ISO");
		}
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value;
	}
}
