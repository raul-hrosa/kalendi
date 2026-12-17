package com.rhrosa.automation.appointments;

import java.time.Instant;

import jakarta.validation.constraints.NotNull;

public record RescheduleAppointmentRequest(@NotNull(message = "Informe o horário") Instant startsAt) {
}
