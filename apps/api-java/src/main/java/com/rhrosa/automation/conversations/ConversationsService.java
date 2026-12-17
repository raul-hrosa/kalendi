package com.rhrosa.automation.conversations;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.automation.AutomationEvent;
import com.rhrosa.automation.automation.AutomationEventRepository;
import com.rhrosa.automation.automation.AutomationExecution;
import com.rhrosa.automation.automation.AutomationExecutionRepository;
import com.rhrosa.automation.automation.AutomationRunner;
import com.rhrosa.automation.automation.EventReason;
import com.rhrosa.automation.automation.ExecutionStatus;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.engine.Outbound;
import com.rhrosa.automation.engine.Steps;
import com.rhrosa.automation.messaging.OutboundMessages;
import com.rhrosa.automation.messaging.Sender;

/** Conversas e mensagens do painel (spec 7.3). */
@Service
public class ConversationsService {

	static final int MAX_PAGE = 100;
	static final int DEFAULT_PAGE = 30;
	static final int MAX_MESSAGES = 500;
	static final int DEFAULT_MESSAGES = 200;
	private static final int APPOINTMENTS_IN_DETAIL = 10;
	private static final int TX_TIMEOUT_SECONDS = 15;

	private final ConversationRepository conversations;
	private final MessageRepository messages;
	private final AutomationExecutionRepository executions;
	private final AutomationEventRepository events;
	private final AppointmentRepository appointments;
	private final UserRepository users;
	private final OutboundMessages outbound;
	private final AutomationRunner runner;
	private final TransactionTemplate transactions;

	ConversationsService(ConversationRepository conversations, MessageRepository messages,
			AutomationExecutionRepository executions, AutomationEventRepository events,
			AppointmentRepository appointments, UserRepository users, OutboundMessages outbound,
			AutomationRunner runner, TransactionTemplate transactions) {
		this.conversations = conversations;
		this.messages = messages;
		this.executions = executions;
		this.events = events;
		this.appointments = appointments;
		this.users = users;
		this.outbound = outbound;
		this.runner = runner;
		this.transactions = new TransactionTemplate(transactions.getTransactionManager());
		this.transactions.setTimeout(TX_TIMEOUT_SECONDS);
	}

	// ───────────── leitura ─────────────

	/** Uma página, mais recentes primeiro; {@code nextCursor} nulo indica a última. */
	public Map<String, Object> list(ConversationStatus status, ConversationMode mode, UUID cursor, int limit) {
		return readOnly(() -> {
			Conversation after = cursor == null ? null : conversations.findById(cursor).orElse(null);
			List<Conversation> rows = conversations.findPage(status != null, status == null ? ConversationStatus.OPEN : status,
					mode != null, mode == null ? ConversationMode.BOT : mode, after != null,
					after == null ? Instant.EPOCH : after.getLastMessageAt(), after == null ? new UUID(0, 0) : after.getId(),
					PageRequest.ofSize(limit + 1));
			boolean hasMore = rows.size() > limit;
			List<Conversation> page = hasMore ? rows.subList(0, limit) : rows;
			Map<String, Object> out = new HashMap<>();
			out.put("items", items(page));
			out.put("nextCursor", hasMore ? page.get(page.size() - 1).getId() : null);
			return out;
		});
	}

	/** As conversas mais recentes (últimas mensagens primeiro), no formato da lista. */
	public List<ConversationListItem> recent(int limit) {
		return readOnly(() -> items(conversations.findRecent(PageRequest.ofSize(limit))));
	}

	/** Monta os itens da lista: duas consultas para a página inteira, não duas por conversa. */
	private List<ConversationListItem> items(List<Conversation> page) {
		List<UUID> ids = page.stream().map(Conversation::getId).toList();
		Map<UUID, Message> last = ids.isEmpty() ? Map.of()
				: messages.lastOf(ids).stream().collect(Collectors.toMap(m -> m.getConversation().getId(),
						Function.identity(), (a, b) -> a));
		Map<UUID, AutomationExecution> latest = latestExecutions(ids);
		return page.stream().map(c -> ConversationListItem.of(c, last.get(c.getId()), latest.get(c.getId()))).toList();
	}

	private Map<UUID, AutomationExecution> latestExecutions(Collection<UUID> ids) {
		Map<UUID, AutomationExecution> latest = new HashMap<>();
		if (!ids.isEmpty()) {
			// já vem da mais recente para a mais antiga: a primeira de cada conversa vale
			executions.findOfConversations(ids).forEach(e -> latest.putIfAbsent(e.getConversationId(), e));
		}
		return latest;
	}

	public ConversationSummary summary() {
		return readOnly(() -> new ConversationSummary(conversations.countByStatus(ConversationStatus.OPEN),
				conversations.countByStatusAndMode(ConversationStatus.OPEN, ConversationMode.HUMAN)));
	}

	public ConversationDetail detail(UUID id) {
		return readOnly(() -> {
			Conversation c = conversations.findDetail(id).orElseThrow(ConversationsService::notFound);
			Message last = messages.lastOf(List.of(id)).stream().findFirst().orElse(null);
			AutomationExecution execution = latestExecutions(List.of(id)).get(id);
			Instant windowEnd = OutboundMessages.replyWindowEnd(c);
			List<Appointment> recent = appointments.findRecentByContact(c.getContact().getId(),
					PageRequest.ofSize(APPOINTMENTS_IN_DETAIL));
			return ConversationDetail.of(ConversationListItem.of(c, last, execution), c, Iso.format(windowEnd), recent);
		});
	}

	/** Em ordem crescente. Sem {@code after}, as últimas {@code limit}. */
	public Map<String, Object> messages(UUID id, UUID after, int limit) {
		return readOnly(() -> {
			conversations.findById(id).orElseThrow(ConversationsService::notFound);
			List<Message> rows;
			if (after != null) {
				long seq = messages.findSeq(after, id).orElseThrow(() -> new AppException(
						ErrorCode.VALIDATION_FAILED, "Cursor de mensagens inválido", HttpStatus.BAD_REQUEST, null));
				rows = messages.findAfter(id, seq, PageRequest.ofSize(limit));
			}
			else {
				rows = new java.util.ArrayList<>(messages.findLatest(id, PageRequest.ofSize(limit)));
				java.util.Collections.reverse(rows);
			}
			return Map.of("items", rows.stream().map(MessageView::of).toList());
		});
	}

	// ───────────── ações ─────────────

	/** Atendente envia texto. Em modo BOT (ou sem responsável), assume a conversa antes (spec 7.3, regra 4). */
	public SendMessageResponse send(UUID id, String text, AuthInfo actor) {
		UUID messageId = transactions.execute(t -> {
			Conversation c = lock(id);
			requireOpen(c);
			if (!c.isBotMode() && c.getAssignedUser() != null) {
				// já está com um atendente: só envia
			}
			else {
				takeOver(c, actor);
			}
			return outbound.record(c, new Outbound.Plain(text), Sender.human(actor.userId()));
		});
		outbound.dispatch(List.of(messageId));
		return readOnly(() -> new SendMessageResponse(
				MessageView.of(messages.findViewById(messageId).orElseThrow()),
				ConversationState.of(conversations.findDetail(id).orElseThrow())));
	}

	/** HUMAN: o atendente assume. BOT: devolve ao bot, que recomeça pelo menu (spec 5.5). */
	public ConversationState setMode(UUID id, ConversationMode mode, AuthInfo actor) {
		if (mode == ConversationMode.HUMAN) {
			transactions.executeWithoutResult(t -> {
				Conversation c = lock(id);
				requireOpen(c);
				if (!c.isBotMode() && c.getAssignedUser() != null && c.getAssignedUser().getId().equals(actor.userId())) {
					return;
				}
				takeOver(c, actor);
			});
		}
		else {
			Conversation c = readOnly(() -> conversations.findById(id).orElseThrow(ConversationsService::notFound));
			requireOpen(c);
			runner.handback(id, actor.userId());
		}
		return state(id);
	}

	public ConversationState close(UUID id, AuthInfo actor) {
		readOnly(() -> conversations.findById(id).orElseThrow(ConversationsService::notFound));
		runner.close(id, actor.userId(), "Conversa encerrada por " + actor.name() + ".");
		return state(id);
	}

	/**
	 * Passa a conversa para o atendente: modo HUMAN, responsável e aviso do sistema. A execução ativa termina em
	 * HUMAN_HANDOFF, como na transferência pelo bot, para o funil registrar onde o fluxo parou.
	 */
	private void takeOver(Conversation c, AuthInfo actor) {
		Instant now = Instant.now();
		executions.findByConversationIdAndStatus(c.getId(), ExecutionStatus.ACTIVE).stream().findFirst()
				.ifPresent(e -> {
					events.save(new AutomationEvent(e.getId(), c.getId(), e.getCurrentStep(), Steps.HUMAN_HANDOFF,
							EventReason.HANDOFF));
					e.setCurrentStep(Steps.HUMAN_HANDOFF);
					e.setStatus(ExecutionStatus.COMPLETED);
				});
		c.assignTo(users.getReferenceById(actor.userId()), now);
		outbound.record(c, new Outbound.Plain("Atendimento assumido por " + actor.name()), Sender.system(actor.userId()));
	}

	/** Trava a conversa (uma ação por vez, como no runner). Outra empresa: 404. */
	private Conversation lock(UUID id) {
		return conversations.lockById(id).orElseThrow(ConversationsService::notFound);
	}

	private static void requireOpen(Conversation c) {
		if (!c.isOpen()) {
			throw new AppException(ErrorCode.CONFLICT, "A conversa está encerrada", HttpStatus.CONFLICT, null);
		}
	}

	private ConversationState state(UUID id) {
		return readOnly(() -> ConversationState.of(conversations.findDetail(id).orElseThrow()));
	}

	private <T> T readOnly(java.util.function.Supplier<T> work) {
		TransactionTemplate template = new TransactionTemplate(transactions.getTransactionManager());
		template.setReadOnly(true);
		return template.execute(t -> work.get());
	}

	private static AppException notFound() {
		return IdPath.notFound("Conversa");
	}
}
