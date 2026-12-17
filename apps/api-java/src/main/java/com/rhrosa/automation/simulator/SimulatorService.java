package com.rhrosa.automation.simulator;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.automation.AutomationRunner;
import com.rhrosa.automation.automation.InboundMessage;
import com.rhrosa.automation.automation.Received;
import com.rhrosa.automation.automation.InboundMessages;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.ratelimit.RateLimiter;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.contacts.Contact;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.conversations.ChannelAccount;
import com.rhrosa.automation.conversations.ChannelAccountRepository;
import com.rhrosa.automation.conversations.ChannelType;
import com.rhrosa.automation.conversations.Conversation;
import com.rhrosa.automation.conversations.ConversationRepository;
import com.rhrosa.automation.conversations.ConversationStatus;
import com.rhrosa.automation.conversations.Message;
import com.rhrosa.automation.conversations.MessageDirection;
import com.rhrosa.automation.conversations.MessageRepository;
import com.rhrosa.automation.conversations.SenderType;
import com.rhrosa.automation.messaging.ChannelInput;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettings;
import com.rhrosa.automation.tenant.TenantSettingsRepository;

/**
 * Simulador de WhatsApp (spec 4.4): o visitante de uma empresa conversa com o bot sem passar por um provedor. É a
 * mesma porta de entrada dos canais reais ({@link InboundMessages}), só que o "provedor" é esta API.
 */
@Service
class SimulatorService {

	private static final int PAGE = 200;
	private static final int PHONE_ATTEMPTS = 5;
	private static final Duration DEFAULT_LOOKBACK = Duration.ofSeconds(30);

	private final TenantRepository tenants;
	private final TenantSettingsRepository settings;
	private final ChannelAccountRepository channels;
	private final ContactRepository contacts;
	private final ConversationRepository conversations;
	private final MessageRepository messages;
	private final InboundMessages inbound;
	private final AutomationRunner runner;
	private final SimulatorTokenService tokens;
	private final PasswordEncoder passwords;
	private final RateLimiter limiter;
	private final TransactionTemplate transactions;
	/** Janela de reenvio do cursor; ajustável porque o teste de ordem de gravação precisa dela zerada. */
	private volatile Duration cursorLookback = DEFAULT_LOOKBACK;

	SimulatorService(TenantRepository tenants, TenantSettingsRepository settings, ChannelAccountRepository channels,
			ContactRepository contacts, ConversationRepository conversations, MessageRepository messages,
			InboundMessages inbound, AutomationRunner runner, SimulatorTokenService tokens,
			PasswordEncoder passwords, RateLimiter limiter, TransactionTemplate transactions) {
		this.tenants = tenants;
		this.settings = settings;
		this.channels = channels;
		this.contacts = contacts;
		this.conversations = conversations;
		this.messages = messages;
		this.inbound = inbound;
		this.runner = runner;
		this.tokens = tokens;
		this.passwords = passwords;
		this.limiter = limiter;
		this.transactions = transactions;
	}

	void cursorLookback(Duration lookback) {
		this.cursorLookback = lookback;
	}

	/** A empresa do endereço e o canal do simulador, ou o 404 único de "simulador indisponível". */
	private record Target(Tenant tenant, TenantSettings settings, ChannelAccount channel) {
	}

	private Target resolve(String slug) {
		Optional<ChannelAccount> channel = channels.findActive(ChannelType.SIMULATOR, slug);
		Optional<Tenant> tenant = channel.flatMap(c -> tenants.findById(c.getTenantId()));
		Optional<TenantSettings> config = tenant.flatMap(t -> settings.findById(t.getId()));
		if (config.isEmpty() || tenant.get().getStatus() != Tenant.Status.ACTIVE || !config.get().isSimulatorEnabled()) {
			throw IdPath.notFound("Simulador");
		}
		return new Target(tenant.get(), config.get(), channel.get());
	}

	Map<String, Object> info(String slug) {
		Target t = resolve(slug);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("name", t.tenant().getName());
		out.put("businessType", t.tenant().getBusinessType());
		out.put("requiresAccessCode", t.settings().getSimulatorAccessCodeHash() != null);
		return out;
	}

	Map<String, Object> createSession(String slug, CreateSimulatorSessionRequest body, String ip) {
		limiter.consume("sessions:ip:" + ip, SimulatorLimits.SESSIONS_PER_IP);
		Target t = resolve(slug);
		checkAccessCode(t.settings(), body.accessCode());
		String phone = body.phone() == null || body.phone().isEmpty() ? null : SimulatorPhone.normalize(body.phone());
		if (body.phone() != null && !body.phone().isEmpty() && phone == null) {
			throw new FieldErrors().add("phone", "Telefone inválido").throwNow();
		}
		UUID tenantId = t.tenant().getId();
		record Started(UUID contactId, String phone, UUID conversationId) {
		}
		Started started = TenantContext.runAs(tenantId, () -> transactions.execute(s -> {
			Contact contact = contactFor(body.name(), phone);
			UUID conversationId = conversations.findOpen(contact.getId(), t.channel().getId(), ConversationStatus.OPEN)
					.map(Conversation::getId).orElse(null);
			return new Started(contact.getId(), contact.getPhone(), conversationId);
		}));
		String token = tokens.sign(new SimulatorSession(tenantId, started.contactId(), t.channel().getId(), started.phone()));
		Map<String, Object> contact = new LinkedHashMap<>();
		contact.put("name", body.name());
		contact.put("phone", started.phone());
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("sessionToken", token);
		out.put("conversationId", started.conversationId());
		out.put("contact", contact);
		return out;
	}

	private void checkAccessCode(TenantSettings config, String code) {
		String hash = config.getSimulatorAccessCodeHash();
		if (hash != null && (code == null || code.isEmpty() || !passwords.matches(code, hash))) {
			throw new AppException(ErrorCode.FORBIDDEN, "Código de acesso incorreto", HttpStatus.FORBIDDEN, null);
		}
	}

	/** O contato do telefone (com o nome atualizado), ou um novo; sem telefone, sorteia um que ainda não exista. */
	private Contact contactFor(String name, String phone) {
		if (phone != null) {
			Contact existing = contacts.findByPhone(phone).stream().findFirst().orElse(null);
			if (existing != null) {
				existing.setName(name);
				return existing;
			}
			return contacts.save(new Contact(name, phone));
		}
		for (int attempt = 1; attempt <= PHONE_ATTEMPTS; attempt++) {
			String random = SimulatorPhone.random();
			if (contacts.findByPhone(random).isEmpty()) {
				return contacts.save(new Contact(name, random));
			}
		}
		throw new AppException(ErrorCode.CONFLICT, "Não foi possível gerar um telefone. Tente de novo.",
				HttpStatus.CONFLICT, null);
	}

	private static AppException unauthorized() {
		return new AppException(ErrorCode.UNAUTHORIZED, "Sessão do simulador inválida ou expirada",
				HttpStatus.UNAUTHORIZED, null);
	}

	/**
	 * O visitante do cabeçalho {@code Authorization: Bearer}. O token só diz quem ele era: a cada requisição o canal,
	 * a empresa e o contato são conferidos de novo, então desligar o simulador ou suspender a empresa derruba as
	 * sessões abertas.
	 */
	SimulatorSession authenticate(String authorization) {
		String token = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7).trim() : "";
		SimulatorSession session = tokens.verify(token).orElseThrow(SimulatorService::unauthorized);
		boolean valid = channels.findById(session.channelAccountId())
				.filter(c -> c.isActive() && c.getChannelType() == ChannelType.SIMULATOR
						&& c.getTenantId().equals(session.tenantId()))
				.flatMap(c -> tenants.findById(c.getTenantId()))
				.filter(t -> t.getStatus() == Tenant.Status.ACTIVE)
				.flatMap(t -> settings.findById(t.getId())).filter(TenantSettings::isSimulatorEnabled)
				.flatMap(s -> TenantContext.runAs(session.tenantId(), () -> contacts.findById(session.contactId())))
				.filter(c -> session.phone().equals(c.getPhone())).isPresent();
		if (!valid) {
			throw unauthorized();
		}
		return session;
	}

	Map<String, UUID> send(SimulatorSession session, ChannelInput input, String ip) {
		limiter.consume("messages:ip:" + ip, SimulatorLimits.MESSAGES_PER_IP);
		limiter.consume("messages:tenant:" + session.tenantId(), SimulatorLimits.MESSAGES_PER_TENANT);
		Received received = inbound.receive(new InboundMessage(session.channelAccountId(), session.phone(), input, null));
		Map<String, UUID> out = new LinkedHashMap<>();
		out.put("messageId", received.messageId());
		return out;
	}

	Map<String, Object> messages(SimulatorSession session, UUID after) {
		return TenantContext.runAs(session.tenantId(), () -> {
			Conversation current = current(session);
			List<Message> found = after == null ? latest(current) : sinceCursor(session, after, current);
			Map<String, Object> conversation = null;
			if (current != null) {
				conversation = new LinkedHashMap<>();
				conversation.put("id", current.getId());
				conversation.put("status", current.getStatus());
				conversation.put("mode", current.getMode());
			}
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("conversation", conversation);
			out.put("messages", found.stream().map(SimulatorService::view).toList());
			return out;
		});
	}

	/** A conversa aberta do visitante ou, sem ela, a mais recente (para mostrar que foi encerrada). */
	private Conversation current(SimulatorSession s) {
		return conversations.findOpen(s.contactId(), s.channelAccountId(), ConversationStatus.OPEN)
				.or(() -> conversations.findLatestOf(s.contactId(), s.channelAccountId(), PageRequest.of(0, 1)).stream()
						.findFirst())
				.orElse(null);
	}

	private List<Message> latest(Conversation current) {
		if (current == null) {
			return List.of();
		}
		List<Message> found = new ArrayList<>(
				messages.findVisibleLatest(current.getId(), SenderType.SYSTEM, PageRequest.of(0, PAGE)));
		Collections.reverse(found);
		return found;
	}

	private List<Message> sinceCursor(SimulatorSession s, UUID after, Conversation current) {
		Optional<Message> cursor = messages.findCursor(after, s.contactId(), s.channelAccountId());
		if (cursor.isEmpty()) {
			return latest(current);
		}
		Message c = cursor.get();
		Duration lookback = cursorLookback;
		return messages.findVisibleAfter(s.contactId(), s.channelAccountId(), SenderType.SYSTEM, after, c.getSeq(),
				!lookback.isZero(), c.getCreatedAt().minus(lookback), PageRequest.of(0, PAGE));
	}

	/** Respostas do bot saem estruturadas (botões, lista); o resto, como texto. */
	private static Map<String, Object> view(Message m) {
		boolean structured = m.getDirection() == MessageDirection.OUTBOUND && m.getPayload() != null
				&& m.getPayload().get("type") != null;
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", m.getId());
		out.put("seq", m.getSeq());
		out.put("direction", m.getDirection());
		out.put("senderType", m.getSenderType());
		out.put("content", structured ? m.getPayload() : m.getContent());
		out.put("createdAt", Iso.format(m.getCreatedAt()));
		return out;
	}

	/** Encerra a conversa aberta, se houver; a próxima mensagem abre outra. */
	void restart(SimulatorSession session) {
		TenantContext.runAs(session.tenantId(), () -> {
			conversations.findOpen(session.contactId(), session.channelAccountId(), ConversationStatus.OPEN)
					.ifPresent(c -> runner.close(c.getId(), null, "Conversa reiniciada pelo visitante."));
			return null;
		});
	}
}
