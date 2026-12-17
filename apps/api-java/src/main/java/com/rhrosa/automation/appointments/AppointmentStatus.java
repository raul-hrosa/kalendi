package com.rhrosa.automation.appointments;

import java.util.List;

public enum AppointmentStatus {
	CONFIRMED, CANCELLED, COMPLETED, NO_SHOW,
	/** Pedido do link público aguardando o psicólogo; ocupa o horário. */
	PENDING, DECLINED,
	/** Pedido que ninguém respondeu em 48 horas. */
	EXPIRED;

	/** Estados que liberam o horário: não contam como ocupação da agenda. */
	public static final List<AppointmentStatus> INACTIVE = List.of(CANCELLED, DECLINED, EXPIRED);
}
