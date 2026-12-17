package com.rhrosa.automation.series;

import java.util.List;
import java.util.UUID;

import com.rhrosa.automation.appointments.AppointmentView;

/** O que a criação de uma série fez. {@code seriesId} é nulo quando nenhuma data pôde ser criada (nada é gravado). */
public record SeriesResult(UUID seriesId, List<AppointmentView> created, List<Skipped> skipped) {

	public enum Reason { BUSY, OUTSIDE_HOURS, PAST }

	public record Skipped(String date, Reason reason) {
	}

	public record Ended(int cancelled) {
	}
}
