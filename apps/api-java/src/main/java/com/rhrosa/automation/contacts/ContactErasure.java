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
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.patientaccess.PatientAccessTokenRepository;
import com.rhrosa.automation.series.AppointmentSeriesRepository;

/**
 * Apagar o paciente (LGPD) sem apagar o financeiro: o cadastro vira "Paciente removido", as sessões futuras são
 * canceladas, o texto livre (anotações e motivos de cancelamento) some, e os links de acesso são apagados.
 * Valor, status e pagamento das sessões já feitas ficam como estão. É irreversível.
 */
@Service
public class ContactErasure {

	private static final List<AppointmentStatus> ACTIVE = List.of(AppointmentStatus.CONFIRMED,
			AppointmentStatus.PENDING);

	private final ContactRepository contacts;
	private final AppointmentRepository appointments;
	private final AppointmentSeriesRepository series;
	private final PatientAccessTokenRepository accessTokens;
	private final AuditService audit;

	ContactErasure(ContactRepository contacts, AppointmentRepository appointments,
			AppointmentSeriesRepository series, PatientAccessTokenRepository accessTokens, AuditService audit) {
		this.contacts = contacts;
		this.appointments = appointments;
		this.series = series;
		this.accessTokens = accessTokens;
		this.audit = audit;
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

		appointments.scrubFreeText(id, now);
		int cancelled = appointments.cancelFuture(id, now, AppointmentStatus.CANCELLED, ACTIVE, "Paciente removido");
		series.findActiveByContacts(List.of(id)).forEach(s -> s.end(now));
		if (email != null) {
			accessTokens.deleteByEmail(email);
		}
		contact.erase(now);

		// o evento guarda só contagens: nada que identifique o paciente
		audit.record(AuditEntry.of("contact.erased", auth.userId(), auth.tenantId(), null)
				.withMetadata(Map.of("contactId", id.toString(), "cancelledSessions", cancelled)));
		return new Result(true, cancelled);
	}
}
