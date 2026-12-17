package com.rhrosa.automation.contacts;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.automation.AutomationEventRepository;
import com.rhrosa.automation.automation.AutomationExecutionRepository;
import com.rhrosa.automation.automation.ConversationOutcomeRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.google.MeetService;
import com.rhrosa.automation.conversations.ConversationRepository;
import com.rhrosa.automation.conversations.MessageRepository;
import com.rhrosa.automation.patientaccess.PatientAccessTokenRepository;
import com.rhrosa.automation.series.AppointmentSeriesRepository;

/**
 * Apagar o paciente (LGPD) sem apagar o financeiro: o cadastro vira "Paciente removido", as sessões futuras são
 * canceladas, o texto livre (anotações e motivos de cancelamento) some, e conversas e links de acesso são apagados.
 * Valor, status e pagamento das sessões já feitas ficam como estão. É irreversível.
 */
@Service
public class ContactErasure {

	private static final List<AppointmentStatus> ACTIVE = List.of(AppointmentStatus.CONFIRMED,
			AppointmentStatus.PENDING);

	private final ContactRepository contacts;
	private final AppointmentRepository appointments;
	private final AppointmentSeriesRepository series;
	private final ConversationRepository conversations;
	private final MessageRepository messages;
	private final AutomationExecutionRepository executions;
	private final AutomationEventRepository events;
	private final ConversationOutcomeRepository outcomes;
	private final PatientAccessTokenRepository accessTokens;
	private final AuditService audit;
	private final MeetService meet;

	ContactErasure(ContactRepository contacts, AppointmentRepository appointments,
			AppointmentSeriesRepository series, ConversationRepository conversations, MessageRepository messages,
			AutomationExecutionRepository executions, AutomationEventRepository events,
			ConversationOutcomeRepository outcomes, PatientAccessTokenRepository accessTokens, AuditService audit,
			MeetService meet) {
		this.contacts = contacts;
		this.appointments = appointments;
		this.series = series;
		this.conversations = conversations;
		this.messages = messages;
		this.executions = executions;
		this.events = events;
		this.outcomes = outcomes;
		this.accessTokens = accessTokens;
		this.audit = audit;
		this.meet = meet;
	}

	/** O resultado devolvido ao painel. */
	public record Result(boolean erased, int cancelledSessions) {
	}

	@Transactional
	public Result erase(UUID id, AuthInfo auth) {
		if (auth.role() != MembershipRole.ADMIN) {
			throw new AppException(ErrorCode.FORBIDDEN, "Só quem administra a conta pode apagar um paciente",
					HttpStatus.FORBIDDEN, null);
		}
		Contact contact = contacts.findActiveById(id).orElseThrow(() -> IdPath.notFound("Contato"));
		Instant now = Instant.now();
		String email = contact.getEmail();
		List<UUID> conversationIds = conversations.idsByContact(id);

		appointments.scrubFreeText(id, now);
		// os eventos do Google são apagados depois do commit; os ids vêm antes do cancelamento
		List<UUID> withEvent = appointments.idsWithEventOfContact(id, now, ACTIVE);
		int cancelled = appointments.cancelFuture(id, now, AppointmentStatus.CANCELLED, ACTIVE, "Paciente removido");
		series.findActiveByContacts(List.of(id)).forEach(s -> s.end(now));
		if (!conversationIds.isEmpty()) {
			// filhos antes das conversas: mensagens, eventos, resultados e execuções
			messages.deleteByConversations(conversationIds);
			events.deleteByConversations(conversationIds);
			outcomes.deleteByConversations(conversationIds);
			executions.deleteByConversations(conversationIds);
			conversations.deleteByContact(id);
		}
		if (email != null) {
			accessTokens.deleteByEmail(email);
		}
		contact.erase(now);

		meet.releaseManyAfterCommit(auth.tenantId(), withEvent);

		// o evento guarda só contagens: nada que identifique o paciente
		audit.record(AuditEntry.of("contact.erased", auth.userId(), auth.tenantId(), null)
				.withMetadata(Map.of("contactId", id.toString(), "cancelledSessions", cancelled, "conversations",
						conversationIds.size())));
		return new Result(true, cancelled);
	}
}
