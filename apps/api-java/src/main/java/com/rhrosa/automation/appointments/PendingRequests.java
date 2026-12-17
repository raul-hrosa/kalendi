package com.rhrosa.automation.appointments;

import java.time.Duration;

import org.springframework.http.HttpStatus;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

/** Regras dos pedidos do link público: esperam resposta por 48 horas; depois expiram e liberam o horário. */
public final class PendingRequests {

	/** Quanto um pedido espera resposta antes de expirar. */
	public static final Duration TTL = Duration.ofHours(48);

	private PendingRequests() {
	}

	/** Só um pedido ainda pendente muda; um expirado explica que o horário foi liberado. */
	static void requirePending(Appointment appointment) {
		if (appointment.getStatus() == AppointmentStatus.PENDING) {
			return;
		}
		String message = appointment.getStatus() == AppointmentStatus.EXPIRED
				? "Este pedido expirou e o horário foi liberado" : "Só um pedido pendente pode ser respondido";
		throw new AppException(ErrorCode.CONFLICT, message, HttpStatus.CONFLICT, null);
	}
}
