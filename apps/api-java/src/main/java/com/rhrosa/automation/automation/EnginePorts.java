package com.rhrosa.automation.automation;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentModality;
import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentSource;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.conversations.Conversation;
import com.rhrosa.automation.engine.Availability;
import com.rhrosa.automation.engine.FaqItem;
import com.rhrosa.automation.engine.Ports;
import com.rhrosa.automation.engine.ServiceInfo;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.faq.FaqRepository;
import com.rhrosa.automation.services.ServiceRepository;
import com.rhrosa.automation.tenant.TenantRepository;

/** As portas do motor sobre o banco. Todas rodam na transação do runner, com a empresa já no contexto. */
@Component
class EnginePorts {

	/** Até quantos dias o motor oferece. */
	private static final int MAX_DAYS_OFFERED = 10;

	private final ServiceRepository services;
	private final FaqRepository faq;
	private final AppointmentRepository appointments;
	private final TenantRepository tenants;

	EnginePorts(ServiceRepository services, FaqRepository faq, AppointmentRepository appointments,
			TenantRepository tenants) {
		this.services = services;
		this.faq = faq;
		this.appointments = appointments;
		this.tenants = tenants;
	}

	Ports.Deps deps(LoadedTenant loaded, Conversation conversation, Instant now) {
		return new Ports.Deps(catalog(), slots(loaded.rules()), booking(loaded.rules(), conversation, now));
	}

	private Ports.Catalog catalog() {
		return new Ports.Catalog() {
			@Override
			public List<ServiceInfo> listServices() {
				return services.findAllByActiveTrueOrderBySortOrderAscNameAsc().stream()
						.map(s -> new ServiceInfo(s.getId().toString(), s.getName(), s.getDescription(),
								s.getDurationMinutes(), s.getPrice()))
						.toList();
			}

			@Override
			public List<FaqItem> listFaq() {
				return faq.findAllByActiveTrueOrderBySortOrderAscTitleAsc().stream().map(f -> new FaqItem(
						f.getId().toString(), f.getTitle(), f.getAnswer(), f.getKeywords(), f.getSource())).toList();
			}
		};
	}

	private Ports.Slots slots(Availability.Rules rules) {
		return new Ports.Slots() {
			@Override
			public List<LocalDate> listDays(ServiceInfo service, Instant now) {
				var range = Availability.horizonRange(rules, now);
				return Availability.availableDays(rules, service.durationMinutes(), now,
						busy(range.from(), range.to()), MAX_DAYS_OFFERED);
			}

			@Override
			public List<Instant> listTimes(ServiceInfo service, LocalDate date, Instant now) {
				var range = Availability.horizonRange(rules, now);
				return Availability.slotsForDay(rules, date, service.durationMinutes(), now,
						busy(range.from(), range.to()));
			}
		};
	}

	/**
	 * Revalida o horário e cria o agendamento na transação do runner (spec 5.6). Trava a empresa antes de olhar os
	 * horários ocupados: duas reservas ao mesmo tempo viram uma fila, e a segunda vê a primeira.
	 */
	private Ports.Booking booking(Availability.Rules rules, Conversation conversation, Instant now) {
		return request -> {
			int minutes = (int) Duration.between(request.startsAt(), request.endsAt()).toMinutes();
			var range = Availability.horizonRange(rules, now);
			LocalDate day = Zones.localDate(request.startsAt(), rules.timezone());
			boolean valid = Availability.slotsForDay(rules, day, minutes, now, List.of()).contains(request.startsAt());
			if (!valid || request.startsAt().isBefore(range.from()) || !request.startsAt().isBefore(range.to())) {
				return Ports.BookingResult.failed(Ports.BookingResult.Reason.SLOT_INVALID);
			}
			tenants.lockById(TenantContext.required());
			if (!appointments.findBusy(request.startsAt(), request.endsAt(), AppointmentStatus.INACTIVE).isEmpty()) {
				return Ports.BookingResult.failed(Ports.BookingResult.Reason.SLOT_TAKEN);
			}
			String notes = request.customerName() == null || request.customerName().isEmpty() ? null
					: "Agendado pelo bot em nome de " + request.customerName();
			Appointment appointment = new Appointment(conversation.getContact(),
					services.getReferenceById(UUID.fromString(request.serviceId())), AppointmentSource.BOT,
					request.startsAt(), request.endsAt(), AppointmentStatus.CONFIRMED, notes,
					AppointmentModality.IN_PERSON);
			appointment.setConversationId(conversation.getId());
			appointments.saveAndFlush(appointment);
			return Ports.BookingResult.booked(appointment.getId().toString());
		};
	}

	/** Agendamentos que ocupam a agenda entre {@code from} e {@code to}. */
	private List<Availability.Busy> busy(Instant from, Instant to) {
		return appointments.findBusy(from, to, AppointmentStatus.INACTIVE).stream()
				.map(a -> new Availability.Busy(a.getScheduledAt(), a.getEndsAt())).toList();
	}
}
