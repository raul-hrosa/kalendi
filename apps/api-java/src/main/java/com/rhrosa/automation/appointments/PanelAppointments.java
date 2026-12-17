package com.rhrosa.automation.appointments;

import java.util.UUID;
import java.util.function.Function;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.google.GoogleConnectionService;
import com.rhrosa.automation.google.MeetService;
import com.rhrosa.automation.mail.MailDispatcher;
import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.mail.MailTemplates;

import tools.jackson.databind.JsonNode;

/**
 * As ações do painel sobre um agendamento, com o Google Meet em volta. Cada ação roda na sua transação e só depois
 * (já com o commit feito) fala com o Google: nenhuma conexão do banco fica presa esperando uma chamada externa, e uma
 * falha do Google nunca desfaz o que o psicólogo fez. O paciente é avisado por e-mail depois do commit, em segundo
 * plano: sem e-mail no cadastro não se envia nada, e uma falha de envio nunca desfaz a ação.
 */
@Service
public class PanelAppointments {

	private final AppointmentsService appointments;
	private final MeetService meet;
	private final GoogleConnectionService google;
	private final MailDispatcher mail;

	PanelAppointments(AppointmentsService appointments, MeetService meet, GoogleConnectionService google,
			MailDispatcher mail) {
		this.appointments = appointments;
		this.meet = meet;
		this.google = google;
		this.mail = mail;
	}

	public AppointmentView create(CreateAppointmentRequest body) {
		AppointmentView created = appointments.create(body);
		meet.ensureLink(tenant(), created.id());
		return appointments.detail(created.id());
	}

	/**
	 * Mantém o evento do Meet coerente com a edição. O link colado à mão sempre vence (apaga o evento e fica o link do
	 * psicólogo); presencial apaga evento e link.
	 */
	public AppointmentView update(UUID id, JsonNode body, AuthInfo auth) {
		AppointmentView before = appointments.detail(id);
		AppointmentView after = appointments.update(id, body, auth);
		AppointmentModality nextModality = modalityOf(body);
		if (before.meetAuto()) {
			if (nextModality == AppointmentModality.IN_PERSON) {
				meet.release(tenant(), id, true);
			}
			else if (body.has("meetUrl")) {
				meet.release(tenant(), id, false);
			}
		}
		boolean becameConfirmed = after.status() == AppointmentStatus.CONFIRMED && before.status() != AppointmentStatus.CONFIRMED;
		boolean becameOnline = nextModality == AppointmentModality.ONLINE && before.modality() != AppointmentModality.ONLINE;
		if (becameConfirmed || becameOnline) {
			meet.ensureLink(tenant(), id);
		}
		return appointments.detail(id);
	}

	public AppointmentView reschedule(UUID id, RescheduleAppointmentRequest body) {
		AppointmentView moved = appointments.reschedule(id, body);
		meet.onMoved(tenant(), id);
		notifyPatient(id, n -> MailTemplates.sessionRescheduled(n.email(), n.whenText(), n.online(), n.meetUrl()));
		return appointments.detail(moved.id());
	}

	public AppointmentView cancel(UUID id, String reason, AuthInfo auth) {
		boolean wasConfirmed = appointments.detail(id).status() == AppointmentStatus.CONFIRMED;
		AppointmentView cancelled = appointments.cancel(id, reason, auth);
		meet.onCancelled(tenant(), id);
		if (wasConfirmed) {
			notifyPatient(id, n -> MailTemplates.sessionCancelled(n.email(), n.whenText()));
		}
		return appointments.detail(cancelled.id());
	}

	/** O evento nasce antes da resposta, para o link do Meet já ir nela. */
	public AppointmentView approve(UUID id, String meetUrl, AuthInfo auth) {
		AppointmentView approved = appointments.approve(id, meetUrl, auth);
		if (approved.modality() == AppointmentModality.ONLINE && approved.meetUrl() == null) {
			meet.ensureLink(tenant(), id);
		}
		notifyPatient(id, n -> MailTemplates.requestApproved(n.email(), n.whenText(), n.online(), n.meetUrl()));
		return appointments.detail(id);
	}

	public AppointmentView decline(UUID id, AuthInfo auth) {
		AppointmentView declined = appointments.decline(id, auth);
		notifyPatient(id, n -> MailTemplates.requestDeclined(n.email(), n.whenText()));
		return declined;
	}

	private void notifyPatient(UUID id, Function<AppointmentsService.PatientNotice, MailMessage> template) {
		try {
			AppointmentsService.PatientNotice notice = appointments.patientNotice(id);
			if (notice.email() != null) {
				mail.send(template.apply(notice));
			}
		}
		catch (RuntimeException e) {
			// O aviso é cortesia: nada aqui desfaz o que o psicólogo acabou de fazer.
		}
	}

	/** Gera o link do Meet de uma sessão online confirmada que ainda não tem um. */
	public AppointmentView generateMeet(UUID id) {
		AppointmentView current = appointments.detail(id);
		if (current.status() != AppointmentStatus.CONFIRMED || current.modality() != AppointmentModality.ONLINE) {
			throw conflict("Só uma sessão online confirmada recebe link do Meet");
		}
		if (current.meetUrl() != null) {
			throw conflict("Esta sessão já tem um link");
		}
		if (google.load(tenant()).isEmpty()) {
			throw unavailable("Conecte a conta Google em Configurações para gerar o link");
		}
		if (meet.ensureLink(tenant(), id) == MeetService.Ensure.FAILED) {
			throw unavailable("Não foi possível gerar o link agora. Tente de novo em instantes");
		}
		return appointments.detail(id);
	}

	private static UUID tenant() {
		return TenantContext.required();
	}

	private static AppointmentModality modalityOf(JsonNode body) {
		JsonNode node = body.get("modality");
		return node != null && node.isString() ? AppointmentModality.valueOf(node.asString()) : null;
	}

	private static AppException conflict(String message) {
		return new AppException(ErrorCode.CONFLICT, message, HttpStatus.CONFLICT, null);
	}

	private static AppException unavailable(String message) {
		return new AppException(ErrorCode.INTERNAL, message, HttpStatus.SERVICE_UNAVAILABLE, null);
	}
}
