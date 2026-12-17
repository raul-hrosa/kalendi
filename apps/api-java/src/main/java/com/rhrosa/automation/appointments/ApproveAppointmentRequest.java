package com.rhrosa.automation.appointments;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Aprovação de um pedido do link público; sessão online aceita o link da reunião. */
public record ApproveAppointmentRequest(
		@Size(max = MeetUrl.MAX, message = MeetUrl.MESSAGE) @Pattern(regexp = MeetUrl.REGEX,
				message = MeetUrl.MESSAGE) String meetUrl) {
}
