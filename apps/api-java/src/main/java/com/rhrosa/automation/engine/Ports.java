package com.rhrosa.automation.engine;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** O que o motor pede ao mundo de fora. Implementadas pelo runner; nos testes, por agendas em memória. */
public final class Ports {

	private Ports() {
	}

	/** Leitura do catálogo da empresa: só itens ativos, já ordenados. */
	public interface Catalog {
		List<ServiceInfo> listServices();

		List<FaqItem> listFaq();
	}

	public interface Slots {
		/** Dias locais com vaga para o serviço (até 10). */
		List<LocalDate> listDays(ServiceInfo service, Instant now);

		/** Horários de início livres no dia. */
		List<Instant> listTimes(ServiceInfo service, LocalDate date, Instant now);
	}

	public record BookingRequest(String serviceId, Instant startsAt, Instant endsAt, String customerName) {
	}

	public record BookingResult(boolean ok, String appointmentId, Reason reason) {

		public enum Reason { SLOT_TAKEN, SLOT_INVALID }

		public static BookingResult booked(String appointmentId) {
			return new BookingResult(true, appointmentId, null);
		}

		public static BookingResult failed(Reason reason) {
			return new BookingResult(false, null, reason);
		}
	}

	/** Cria o agendamento revalidando o horário na mesma transação do runner (spec 5.6). */
	public interface Booking {
		BookingResult book(BookingRequest request);
	}

	public record Deps(Catalog catalog, Slots availability, Booking booking) {
	}
}
