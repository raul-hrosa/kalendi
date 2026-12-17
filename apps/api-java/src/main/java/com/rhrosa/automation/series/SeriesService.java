package com.rhrosa.automation.series;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.appointments.AgendaRules;
import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentSource;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.appointments.AppointmentView;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.contacts.Contact;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.engine.Availability;
import com.rhrosa.automation.google.MeetService;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.services.ServiceOffering;
import com.rhrosa.automation.services.ServiceRepository;
import com.rhrosa.automation.tenant.TenantRepository;

/** Séries semanais de sessões: cada data é uma sessão independente (spec 7.5). */
@Service
public class SeriesService {

	static final String ENDED_REASON = "Atendimento recorrente encerrado";

	private final AppointmentSeriesRepository series;
	private final AppointmentRepository appointments;
	private final ContactRepository contacts;
	private final ServiceRepository services;
	private final TenantRepository tenants;
	private final AgendaRules agenda;
	private final MeetService meet;

	SeriesService(AppointmentSeriesRepository series, AppointmentRepository appointments, ContactRepository contacts,
			ServiceRepository services, TenantRepository tenants, AgendaRules agenda, MeetService meet) {
		this.series = series;
		this.appointments = appointments;
		this.contacts = contacts;
		this.services = services;
		this.tenants = tenants;
		this.agenda = agenda;
		this.meet = meet;
	}

	/**
	 * Cria uma sessão por data. Datas passadas, fora do expediente ou ocupadas são puladas e listadas. Trava a
	 * agenda da empresa: os horários ocupados lidos aqui não mudam até o fim da transação.
	 */
	@Transactional
	public SeriesResult create(CreateSeriesRequest body) {
		UUID tenantId = TenantContext.required();
		tenants.lockById(tenantId);
		Contact contact = contacts.findActiveById(body.contactId()).orElseThrow(() -> IdPath.notFound("Contato"));
		ServiceOffering service = services.findById(body.serviceId())
				.orElseThrow(() -> IdPath.notFound("Serviço"));
		if (!service.isActive()) {
			throw new AppException(ErrorCode.VALIDATION_FAILED, "Este serviço está desativado",
					HttpStatus.BAD_REQUEST, null);
		}

		Instant now = Instant.now();
		// mesma regra do painel: sem antecedência mínima; o passado é tratado à parte
		Availability.Rules rules = agenda.forPanel(tenantId);
		LocalDate date = body.startsOn() != null ? body.startsOn() : Zones.localDate(now, rules.timezone());
		while (date.getDayOfWeek().getValue() != body.weekday()) {
			date = date.plusDays(1);
		}
		var time = java.time.LocalTime.parse(body.startTime());
		int minutes = service.getDurationMinutes();

		AppointmentSeries created = series.save(new AppointmentSeries(contact.getId(), service.getId(),
				body.weekday(), body.startTime(), body.modality(), date, body.count()));

		// uma consulta para o período inteiro, não uma por data
		Instant first = Zones.toInstant(date, time, rules.timezone());
		Instant last = Zones.toInstant(date.plusWeeks(body.count()), time, rules.timezone());
		List<Availability.Busy> busy = appointments.findBusy(first, last.plus(Duration.ofMinutes(minutes)),
				AppointmentStatus.INACTIVE).stream().map(a -> new Availability.Busy(a.getScheduledAt(), a.getEndsAt()))
				.toList();

		List<Appointment> made = new ArrayList<>();
		List<SeriesResult.Skipped> skipped = new ArrayList<>();
		for (int n = 0; n < body.count(); n++, date = date.plusWeeks(1)) {
			Instant startsAt = Zones.toInstant(date, time, rules.timezone());
			Instant endsAt = startsAt.plus(Duration.ofMinutes(minutes));
			if (startsAt.isBefore(now)) {
				skipped.add(new SeriesResult.Skipped(date.toString(), SeriesResult.Reason.PAST));
			}
			else if (!Availability.slotsForDay(rules, date, minutes, now, List.of()).contains(startsAt)) {
				skipped.add(new SeriesResult.Skipped(date.toString(), SeriesResult.Reason.OUTSIDE_HOURS));
			}
			else if (busy.stream().anyMatch(b -> b.start().isBefore(endsAt) && b.end().isAfter(startsAt))) {
				skipped.add(new SeriesResult.Skipped(date.toString(), SeriesResult.Reason.BUSY));
			}
			else {
				Appointment session = new Appointment(contact, service, AppointmentSource.ADMIN, startsAt, endsAt,
						AppointmentStatus.CONFIRMED, null, body.modality());
				session.setSeriesId(created.getId());
				made.add(session);
			}
		}
		if (made.isEmpty()) {
			series.delete(created);
			return new SeriesResult(null, List.of(), skipped);
		}
		appointments.saveAllAndFlush(made);
		return new SeriesResult(created.getId(), made.stream().map(AppointmentView::of).toList(), skipped);
	}

	/** Encerra a série: cancela as sessões futuras ainda confirmadas; as demais ficam. */
	@Transactional
	public SeriesResult.Ended end(UUID id) {
		AppointmentSeries found = series.findById(id)
				.orElseThrow(() -> IdPath.notFound("Atendimento recorrente"));
		Instant now = Instant.now();
		// os eventos do Google são apagados depois do commit; os ids vêm antes do cancelamento
		List<UUID> withEvent = appointments.idsWithEventOfSeries(id, now, AppointmentStatus.CONFIRMED);
		int cancelled = appointments.cancelFutureOfSeries(id, now, AppointmentStatus.CANCELLED,
				AppointmentStatus.CONFIRMED, ENDED_REASON);
		if (found.getEndedAt() == null) {
			found.end(now);
		}
		meet.releaseManyAfterCommit(TenantContext.required(), withEvent);
		return new SeriesResult.Ended(cancelled);
	}
}
