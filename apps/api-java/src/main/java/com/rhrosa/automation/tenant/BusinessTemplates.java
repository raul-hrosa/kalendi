package com.rhrosa.automation.tenant;

import java.util.List;
import java.util.Map;

import com.rhrosa.automation.engine.BusinessHours;
import com.rhrosa.automation.engine.TimeRange;
import com.rhrosa.automation.engine.Weekday;

/** O modelo da psicóloga, aplicado só na criação da empresa: horário, a sessão padrão e o intervalo entre horários. */
public final class BusinessTemplates {

	public record Service(String name, String description, int durationMinutes, Double price) {
	}

	public record Template(BusinessHours businessHours, Service service, int slotIntervalMinutes) {
	}

	private BusinessTemplates() {
	}

	public static Template psychologist() {
		List<TimeRange> day = List.of(TimeRange.of("08:00", "12:00"), TimeRange.of("14:00", "19:00"));
		List<TimeRange> closed = List.of();
		BusinessHours hours = new BusinessHours(Map.of(Weekday.MON, day, Weekday.TUE, day, Weekday.WED, day,
				Weekday.THU, day, Weekday.FRI, day, Weekday.SAT, closed, Weekday.SUN, closed));
		return new Template(hours, new Service("Sessão", null, 50, 180.0), 60);
	}
}
