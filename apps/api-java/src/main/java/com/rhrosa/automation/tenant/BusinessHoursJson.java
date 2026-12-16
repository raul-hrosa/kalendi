package com.rhrosa.automation.tenant;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.engine.BusinessHours;
import com.rhrosa.automation.engine.TimeRange;
import com.rhrosa.automation.engine.Weekday;

import tools.jackson.databind.JsonNode;

/** Horário de funcionamento no formato do banco e do contrato: {@code {"mon":[{"start":"08:00","end":"12:00"}],...}}. */
public final class BusinessHoursJson {

	private static final Pattern HHMM = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d$");

	private BusinessHoursJson() {
	}

	/** Do jsonb gravado para o modelo do motor. */
	public static BusinessHours fromStored(Map<String, List<Map<String, String>>> stored) {
		Map<Weekday, List<TimeRange>> days = new EnumMap<>(Weekday.class);
		for (Weekday day : Weekday.values()) {
			List<TimeRange> blocks = new ArrayList<>();
			for (Map<String, String> b : stored.getOrDefault(day.key(), List.of())) {
				blocks.add(TimeRange.of(b.get("start"), b.get("end")));
			}
			days.put(day, blocks);
		}
		return new BusinessHours(days);
	}

	/** Do modelo do motor para o jsonb (e para a resposta da API): HH:MM, nesta ordem de chaves. */
	public static Map<String, List<Map<String, String>>> toStored(BusinessHours hours) {
		Map<String, List<Map<String, String>>> out = new LinkedHashMap<>();
		for (Weekday day : Weekday.values()) {
			out.put(day.key(), hours.blocks(day).stream()
					.map(r -> Map.of("start", hhmm(r.start()), "end", hhmm(r.end()))).toList());
		}
		return out;
	}

	private static String hhmm(LocalTime time) {
		return "%02d:%02d".formatted(time.getHour(), time.getMinute());
	}

	/** Valida o corpo ({@code businessHours}) como o contrato: 7 dias, até 6 blocos, HH:MM, sem sobreposição. */
	public static BusinessHours parse(JsonNode node, String path, FieldErrors errors) {
		if (node == null || !node.isObject()) {
			errors.add(path, "Horário de funcionamento inválido");
			return null;
		}
		Map<Weekday, List<TimeRange>> days = new EnumMap<>(Weekday.class);
		boolean ok = true;
		for (Weekday day : Weekday.values()) {
			String dayPath = path + "." + day.key();
			JsonNode blocks = node.get(day.key());
			if (blocks == null || !blocks.isArray()) {
				errors.add(dayPath, "Informe os blocos do dia");
				ok = false;
				continue;
			}
			if (blocks.size() > 6) {
				errors.add(dayPath, "Use no máximo 6 blocos");
				ok = false;
				continue;
			}
			List<TimeRange> ranges = new ArrayList<>();
			for (int i = 0; i < blocks.size(); i++) {
				TimeRange range = block(blocks.get(i), dayPath + "." + i, errors);
				if (range == null) {
					ok = false;
				} else {
					ranges.add(range);
				}
			}
			if (ok && overlaps(ranges)) {
				errors.add(dayPath, "Os blocos do dia não podem se sobrepor");
				ok = false;
			}
			days.put(day, ranges);
		}
		return ok ? new BusinessHours(days) : null;
	}

	private static TimeRange block(JsonNode node, String path, FieldErrors errors) {
		String start = node.has("start") && node.get("start").isString() ? node.get("start").asString() : "";
		String end = node.has("end") && node.get("end").isString() ? node.get("end").asString() : "";
		boolean ok = true;
		if (!HHMM.matcher(start).matches()) {
			errors.add(path + ".start", "Use o formato HH:MM");
			ok = false;
		}
		if (!HHMM.matcher(end).matches()) {
			errors.add(path + ".end", "Use o formato HH:MM");
			ok = false;
		}
		if (ok && start.compareTo(end) >= 0) {
			errors.add(path, "O início precisa ser antes do fim");
			ok = false;
		}
		return ok ? TimeRange.of(start, end) : null;
	}

	private static boolean overlaps(List<TimeRange> ranges) {
		List<TimeRange> sorted = ranges.stream().sorted(Comparator.comparing(TimeRange::start)).toList();
		for (int i = 1; i < sorted.size(); i++) {
			if (sorted.get(i - 1).end().isAfter(sorted.get(i).start())) {
				return true;
			}
		}
		return false;
	}
}
