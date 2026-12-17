package com.rhrosa.automation.appointments;

import java.util.UUID;
import java.util.function.Function;

import org.springframework.stereotype.Service;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.mail.MailDispatcher;
import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.mail.MailTemplates;

import tools.jackson.databind.JsonNode;

/**
 * As ações do painel sobre um agendamento. Cada ação roda na sua transação e só depois (já com o commit feito) avisa o
 * paciente por e-mail, em segundo plano: sem e-mail no cadastro não se envia nada, e uma falha de envio nunca desfaz o
 * que o psicólogo fez. O link da sessão online é colado à mão pelo psicólogo.
 */
@Service
public class PanelAppointments {

	private final AppointmentsService appointments;
	private final MailDispatcher mail;

	PanelAppointments(AppointmentsService appointments, MailDispatcher mail) {
		this.appointments = appointments;
		this.mail = mail;
	}

	public AppointmentView create(CreateAppointmentRequest body) {
		return appointments.create(body);
	}

	public AppointmentView update(UUID id, JsonNode body, AuthInfo auth) {
		return appointments.update(id, body, auth);
	}

	public AppointmentView reschedule(UUID id, RescheduleAppointmentRequest body) {
		AppointmentView moved = appointments.reschedule(id, body);
		notifyPatient(id, n -> MailTemplates.sessionRescheduled(n.email(), n.whenText(), n.online(), n.meetUrl()));
		return moved;
	}

	public AppointmentView cancel(UUID id, String reason, AuthInfo auth) {
		boolean wasConfirmed = appointments.detail(id).status() == AppointmentStatus.CONFIRMED;
		AppointmentView cancelled = appointments.cancel(id, reason, auth);
		if (wasConfirmed) {
			notifyPatient(id, n -> MailTemplates.sessionCancelled(n.email(), n.whenText()));
		}
		return cancelled;
	}

	public AppointmentView approve(UUID id, String meetUrl, AuthInfo auth) {
		AppointmentView approved = appointments.approve(id, meetUrl, auth);
		notifyPatient(id, n -> MailTemplates.requestApproved(n.email(), n.whenText(), n.online(), n.meetUrl()));
		return approved;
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
}
