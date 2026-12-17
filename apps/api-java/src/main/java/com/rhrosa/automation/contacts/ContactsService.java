package com.rhrosa.automation.contacts;

import com.rhrosa.automation.common.validation.PriceInput;
import java.util.LinkedHashMap;
import java.math.RoundingMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.appointments.ContactStats;
import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.common.validation.PersonNames;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.common.web.Like;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.conversations.ConversationRepository;
import com.rhrosa.automation.series.AppointmentSeries;
import com.rhrosa.automation.series.AppointmentSeriesRepository;
import com.rhrosa.automation.tenant.PaymentRule;

import tools.jackson.databind.JsonNode;

/**
 * Contatos (spec 7.4). Nascem pelo canal ou pelo cadastro de paciente; o painel edita nome e e-mail. Apagar
 * (anonimizar) o paciente espera a fatia de conversas, que traz as entidades que a LGPD manda remover juntas.
 */
@Service
public class ContactsService {

	/** O mesmo valor do contrato: a lista nunca devolve mais de 100 por página. */
	static final int MAX_PAGE = 100;
	static final int DEFAULT_PAGE = 30;
	private static final String[] WEEKDAYS = { "Segundas", "Terças", "Quartas", "Quintas", "Sextas", "Sábados",
			"Domingos" };
	private static final Pattern PHONE_CHARS = Pattern.compile("[^\\d+]");

	private final ContactRepository contacts;
	private final AppointmentRepository appointments;
	private final ConversationRepository conversations;
	private final AppointmentSeriesRepository series;
	private final AuditService audit;

	ContactsService(ContactRepository contacts, AppointmentRepository appointments,
			ConversationRepository conversations, AppointmentSeriesRepository series, AuditService audit) {
		this.contacts = contacts;
		this.appointments = appointments;
		this.conversations = conversations;
		this.series = series;
		this.audit = audit;
	}

	/** Uma página de contatos, mais recentes primeiro; {@code nextCursor} nulo indica a última. */
	@Transactional(readOnly = true)
	public Map<String, Object> list(String search, UUID cursor, int limit) {
		String text = search == null ? "" : search.trim();
		String pattern = Like.contains(text.toLowerCase(Locale.ROOT));
		String digits = PHONE_CHARS.matcher(text).replaceAll("");
		String phonePattern = Like.contains(digits.isEmpty() ? text : digits);
		Contact after = cursor == null ? null : contacts.findById(cursor).orElse(null);
		List<Contact> rows = contacts.findPage(!text.isEmpty(), pattern, phonePattern, after != null,
				after == null ? Instant.EPOCH : after.getCreatedAt(), after == null ? new UUID(0, 0) : after.getId(),
				PageRequest.ofSize(limit + 1));
		boolean hasMore = rows.size() > limit;
		List<Contact> page = hasMore ? rows.subList(0, limit) : rows;
		Summaries summaries = summaries(page.stream().map(Contact::getId).toList());
		List<ContactListItem> items = page.stream().map(c -> summaries.item(ContactView.of(c))).toList();
		Map<String, Object> result = new HashMap<>();
		result.put("items", items);
		result.put("nextCursor", hasMore ? page.get(page.size() - 1).getId() : null);
		return result;
	}

	/** Cadastro pelo painel; o telefone é único por empresa (409). */
	@Transactional
	public ContactView create(CreateContactRequest body) {
		if (!contacts.findByPhone(body.phone()).isEmpty()) {
			throw phoneTaken();
		}
		Contact contact = new Contact(body.name(), body.phone());
		contact.setEmail(body.email());
		contact.setPaymentRule(body.paymentRule());
		contact.setSessionPrice(body.sessionPrice() == null ? null : body.sessionPrice().setScale(2, RoundingMode.HALF_UP));
		try {
			return ContactView.of(contacts.saveAndFlush(contact));
		}
		catch (DataIntegrityViolationException e) {
			// outro cadastro do mesmo telefone chegou junto: a restrição única do banco decide
			throw phoneTaken();
		}
	}

	@Transactional(readOnly = true)
	public ContactDetail detail(UUID id) {
		Contact c = active(id);
		return ContactDetail.of(ContactView.of(c), conversations.findTop20ByContactIdOrderByLastMessageAtDesc(id),
				appointments.findRecentByContact(id, PageRequest.ofSize(20)));
	}

	@Transactional
	public ContactView update(UUID id, JsonNode body, AuthInfo auth) {
		FieldErrors errors = new FieldErrors();
		JsonFields in = new JsonFields(body, errors);
		if (!body.isObject()) {
			throw errors.add("", "Informe ao menos um campo").throwNow();
		}
		boolean name = in.has("name");
		boolean email = in.has("email");
		boolean rule = in.has("paymentRule");
		boolean price = in.has("sessionPrice");
		if (!name && !email && !rule && !price) {
			throw errors.add("", "Informe ao menos um campo").throwNow();
		}
		String newName = name ? nameOrNull(body.get("name"), errors) : null;
		String newEmail = email ? emailOrNull(body.get("email"), errors) : null;
		PaymentRule newRule = rule ? ruleOrNull(body.get("paymentRule"), errors) : null;
		BigDecimal newPrice = price ? PriceInput.parse(body.get("sessionPrice"), "sessionPrice", errors) : null;
		errors.throwIfAny();
		Contact c = active(id);
		if (name) {
			c.setName(newName);
		}
		if (email) {
			c.setEmail(newEmail);
		}
		if (rule) {
			c.setPaymentRule(newRule);
		}
		if (price && !PriceInput.same(c.getSessionPrice(), newPrice)) {
			// o histórico guarda só o valor e o id: nunca o nome nem o telefone do paciente
			Map<String, Object> meta = new LinkedHashMap<>();
			meta.put("contactId", id.toString());
			meta.put("previousPrice", c.getSessionPrice());
			meta.put("price", newPrice);
			audit.record(AuditEntry.of("contact.price_changed", auth.userId(), auth.tenantId(), null).withMetadata(meta));
			c.setSessionPrice(newPrice);
		}
		contacts.flush();
		return ContactView.of(c);
	}

	/** Tudo o que o sistema guarda sobre o paciente (LGPD). Paciente anonimizado: 404. */
	@Transactional
	public PatientExport export(UUID id, AuthInfo auth) {
		Contact c = active(id);
		audit.record(AuditEntry.of("contact.exported", auth.userId(), auth.tenantId(), null)
				.withMetadata(Map.of("contactId", id.toString())));
		return PatientExport.of(Instant.now(), c, appointments.findAllByContact(id),
				series.findByContactIdOrderByCreatedAtAsc(id));
	}

	// ───────────── apoio ─────────────

	private Contact active(UUID id) {
		return contacts.findActiveById(id).orElseThrow(() -> IdPath.notFound("Contato"));
	}

	/** Próxima sessão, realizadas, valor a receber, série ativa e conversas de uma página, em 3 consultas. */
	private Summaries summaries(List<UUID> ids) {
		if (ids.isEmpty()) {
			return new Summaries(Map.of(), Map.of(), Map.of());
		}
		Map<UUID, ContactStats> stats = new HashMap<>();
		appointments.statsFor(ids, Instant.now(), AppointmentStatus.COMPLETED, AppointmentStatus.CONFIRMED)
				.forEach(s -> stats.put(s.contactId(), s));
		Map<UUID, Long> chats = new HashMap<>();
		conversations.countByContact(ids).forEach(c -> chats.put(c.getContactId(), c.getTotal()));
		Map<UUID, AppointmentSeries> latest = new HashMap<>();
		// a mais recente primeiro: vale a primeira de cada paciente
		series.findActiveByContacts(ids).forEach(s -> latest.putIfAbsent(s.getContactId(), s));
		return new Summaries(stats, chats, latest);
	}

	private record Summaries(Map<UUID, ContactStats> stats, Map<UUID, Long> conversations,
			Map<UUID, AppointmentSeries> series) {

		ContactListItem item(ContactView c) {
			ContactStats s = stats.get(c.id());
			AppointmentSeries latest = series.get(c.id());
			String label = latest == null ? null
					: "%s, %s · %s".formatted(WEEKDAYS[latest.getWeekday() - 1], latest.getStartTime(),
							latest.getModality().name().equals("ONLINE") ? "online" : "presencial");
			return ContactListItem.of(c, conversations.getOrDefault(c.id(), 0L), s == null ? 0 : s.appointments(),
					s == null ? null : Iso.format(s.nextSession()), s == null ? 0 : s.completed(),
					s == null ? ContactListItem.Receivable.NONE
							: new ContactListItem.Receivable(s.receivableCents(), s.unpaidCount()),
					label);
		}
	}

	private static AppException phoneTaken() {
		return new AppException(ErrorCode.CONFLICT, "Já existe um paciente com este telefone", HttpStatus.CONFLICT,
				new FieldErrors().add("phone", "Já existe um paciente com este telefone").details());
	}

	private static String nameOrNull(JsonNode node, FieldErrors errors) {
		if (node.isNull()) {
			return null;
		}
		if (!node.isString()) {
			errors.add("name", "Valor inválido");
			return null;
		}
		String name = Normalize.person(node.asString());
		String problem = PersonNames.violation(name, PersonNames.DEFAULT_MAX);
		if (problem != null) {
			errors.add("name", problem);
			return null;
		}
		return name;
	}

	private static String emailOrNull(JsonNode node, FieldErrors errors) {
		if (node.isNull()) {
			return null;
		}
		String email = node.isString() ? Normalize.email(node.asString()) : null;
		if (email == null || !email.matches(Normalize.EMAIL_REGEX)) {
			errors.add("email", Normalize.EMAIL_MESSAGE);
			return null;
		}
		return email;
	}

	private static PaymentRule ruleOrNull(JsonNode node, FieldErrors errors) {
		if (node.isNull()) {
			return null;
		}
		if (node.isString()) {
			for (PaymentRule rule : PaymentRule.values()) {
				if (rule.name().equals(node.asString())) {
					return rule;
				}
			}
		}
		errors.add("paymentRule", "Valor inválido");
		return null;
	}
}
