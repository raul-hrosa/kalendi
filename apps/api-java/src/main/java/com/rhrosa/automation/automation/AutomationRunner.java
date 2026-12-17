package com.rhrosa.automation.automation;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.contacts.Contact;
import com.rhrosa.automation.conversations.Conversation;
import com.rhrosa.automation.conversations.ConversationRepository;
import com.rhrosa.automation.engine.ContactInfo;
import com.rhrosa.automation.engine.Engine;
import com.rhrosa.automation.engine.FlowAction;
import com.rhrosa.automation.engine.FlowContext;
import com.rhrosa.automation.engine.Outbound;
import com.rhrosa.automation.engine.Steps;
import com.rhrosa.automation.messaging.ChannelInput;
import com.rhrosa.automation.messaging.OutboundFormat;
import com.rhrosa.automation.messaging.OutboundMessages;
import com.rhrosa.automation.messaging.Sender;

/**
 * Aplica o motor a uma conversa (spec 5.1): trava a conversa, carrega a execução, chama o motor, aplica as ações e
 * grava as respostas na mesma transação. O envio pelo canal acontece depois do commit. Roda com a empresa já no
 * {@link TenantContext}.
 */
@Service
public class AutomationRunner {

	private static final Logger log = LoggerFactory.getLogger(AutomationRunner.class);
	private static final String FLOW_KEY = "core_v1";
	private static final Pattern UUID_FORMAT = Pattern
			.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", Pattern.CASE_INSENSITIVE);
	private static final int TX_TIMEOUT_SECONDS = 15;

	private final ConversationRepository conversations;
	private final AutomationExecutionRepository executions;
	private final AutomationEventRepository events;
	private final ConversationOutcomeRepository outcomes;
	private final AutomationFlowRepository flows;
	private final TenantLoader loader;
	private final EnginePorts ports;
	private final OutboundMessages outbound;
	private final TransactionTemplate transactions;

	AutomationRunner(ConversationRepository conversations, AutomationExecutionRepository executions,
			AutomationEventRepository events, ConversationOutcomeRepository outcomes, AutomationFlowRepository flows,
			TenantLoader loader, EnginePorts ports, OutboundMessages outbound, PlatformTransactionManager manager) {
		this.conversations = conversations;
		this.executions = executions;
		this.events = events;
		this.outcomes = outcomes;
		this.flows = flows;
		this.loader = loader;
		this.ports = ports;
		this.outbound = outbound;
		this.transactions = new TransactionTemplate(manager);
		this.transactions.setTimeout(TX_TIMEOUT_SECONDS);
	}

	/** Processa uma mensagem do contato. Não faz nada se a conversa estiver com humano ou encerrada. */
	public void handle(UUID conversationId, ChannelInput input) {
		handle(conversationId, input, Instant.now());
	}

	public void handle(UUID conversationId, ChannelInput input, Instant now) {
		List<UUID> sent;
		try {
			sent = transactions.execute(t -> handleInTransaction(conversationId, input, now));
		}
		catch (RuntimeException e) {
			log.error("Falha no motor na conversa {}; transferindo para humano", conversationId, e);
			sent = fail(conversationId);
		}
		outbound.dispatch(sent);
	}

	private List<UUID> handleInTransaction(UUID conversationId, ChannelInput input, Instant now) {
		Conversation conversation = lock(conversationId);
		if (!conversation.isOpen() || !conversation.isBotMode()) {
			return List.of();
		}
		LoadedTenant loaded = loader.load(TenantContext.required());
		if (input instanceof ChannelInput.Media) {
			return List.of(reply(conversation, new Outbound.Plain(loaded.info().messages().unsupportedMedia())));
		}

		AutomationExecution execution = active(conversationId);
		boolean expired = false;
		if (execution != null && execution.isExpiredAt(now)) {
			execution.setStatus(ExecutionStatus.EXPIRED);
			// o índice de "uma execução ativa por conversa" exige que a antiga saia antes da nova entrar
			executions.flush();
			execution = null;
			expired = true;
		}
		if (execution == null) {
			execution = start(conversation, loaded, now, Engine.initialContext(expired),
					expired ? EventReason.EXPIRED : EventReason.INPUT);
		}

		Steps.Result result = Engine.step(new Steps.Args(execution.getCurrentStep(), execution.getContext(),
				input.toEngine(), now, loaded.info(), new ContactInfo(conversation.getContact().getName()),
				ports.deps(loaded, conversation, now)));
		apply(conversation, execution, result, loaded, now);
		return replyAll(conversation, result.replies());
	}

	private void apply(Conversation conversation, AutomationExecution started, Steps.Result result,
			LoadedTenant loaded, Instant now) {
		AutomationExecution execution = started;
		EventReason reason = EventReason.INPUT;
		for (FlowAction action : result.actions()) {
			switch (action) {
				case FlowAction.SetContactName a -> conversation.getContact().setName(a.name());
				case FlowAction.Outcome a -> outcomes.save(new ConversationOutcome(conversation.getId(),
						execution.getId(), a.moduleKey().key(), a.outcomeType().key(), uuidOrNull(a.refId())));
				case FlowAction.Handoff a -> {
					reason = EventReason.HANDOFF;
					conversation.handOffByBot(now);
				}
				case FlowAction.Close a -> conversation.close(now);
				case FlowAction.Restart a -> {
					execution.setStatus(ExecutionStatus.COMPLETED);
					executions.flush();
					reason = EventReason.GLOBAL_COMMAND;
					execution = start(conversation, loaded, now, FlowContext.empty(), EventReason.INPUT);
				}
			}
		}
		if (!result.state().equals(execution.getCurrentStep())) {
			events.save(new AutomationEvent(execution.getId(), conversation.getId(), execution.getCurrentStep(),
					result.state(), reason));
		}
		execution.setCurrentStep(result.state());
		execution.setContext(result.context());
		execution.setStatus(Steps.isTerminal(result.state()) ? ExecutionStatus.COMPLETED : ExecutionStatus.ACTIVE);
		execution.setExpiresAt(deadline(loaded, now));
	}

	private AutomationExecution start(Conversation conversation, LoadedTenant loaded, Instant now,
			FlowContext context, EventReason reason) {
		AutomationFlow flow = flows.findFirstByKeyAndActiveTrue(FLOW_KEY)
				.orElseThrow(() -> new IllegalStateException("Fluxo " + FLOW_KEY + " não cadastrado"));
		AutomationExecution execution = executions.save(new AutomationExecution(flow.getId(), conversation.getId(),
				Engine.INITIAL_STATE, context, deadline(loaded, now)));
		events.save(new AutomationEvent(execution.getId(), conversation.getId(), null, Engine.INITIAL_STATE, reason));
		return execution;
	}

	private static Instant deadline(LoadedTenant loaded, Instant now) {
		return now.plus(Duration.ofMinutes(loaded.inactivityTimeoutMinutes()));
	}

	private UUID reply(Conversation conversation, Outbound content) {
		return outbound.record(conversation, content, Sender.BOT);
	}

	private List<UUID> replyAll(Conversation conversation, List<Outbound> replies) {
		return OutboundFormat.merge(replies).stream().map(r -> reply(conversation, r)).toList();
	}

	/** Erro inesperado (spec 5.5): execução FAILED, aviso ao contato e conversa para humano. */
	private List<UUID> fail(UUID conversationId) {
		try {
			return transactions.execute(t -> {
				Conversation conversation = lock(conversationId);
				LoadedTenant loaded = loader.load(TenantContext.required());
				executions.findByConversationIdAndStatus(conversationId, ExecutionStatus.ACTIVE)
						.forEach(e -> e.setStatus(ExecutionStatus.FAILED));
				if (!conversation.isOpen()) {
					return List.<UUID>of();
				}
				conversation.handOffByBot(Instant.now());
				return List.of(reply(conversation, new Outbound.Plain(loaded.info().messages().error())));
			});
		}
		catch (RuntimeException e) {
			log.error("Falha ao registrar o erro do motor na conversa {}", conversationId, e);
			return List.of();
		}
	}

	/**
	 * Atendente devolve a conversa ao bot (spec 5.5): cancela a execução anterior, começa outra no menu e envia
	 * "Voltei! Como posso ajudar?".
	 */
	public void handback(UUID conversationId, UUID userId) {
		handback(conversationId, userId, Instant.now());
	}

	public void handback(UUID conversationId, UUID userId, Instant now) {
		List<UUID> sent = transactions.execute(t -> {
			Conversation conversation = lock(conversationId);
			if (!conversation.isOpen() || conversation.isBotMode()) {
				return List.<UUID>of();
			}
			LoadedTenant loaded = loader.load(TenantContext.required());
			executions.findByConversationIdAndStatus(conversationId, ExecutionStatus.ACTIVE)
					.forEach(e -> e.setStatus(ExecutionStatus.CANCELLED));
			executions.flush();
			conversation.returnToBot();
			UUID system = outbound.record(conversation, new Outbound.Plain("Conversa devolvida ao bot."),
					Sender.system(userId));
			AutomationExecution execution = start(conversation, loaded, now, FlowContext.empty(),
					EventReason.HANDBACK);
			Steps.Result result = Engine.handback(loaded.info(), new ContactInfo(conversation.getContact().getName()),
					ports.deps(loaded, conversation, now), now);
			execution.setCurrentStep(result.state());
			execution.setContext(result.context());
			List<UUID> all = new java.util.ArrayList<>();
			all.add(system);
			all.addAll(replyAll(conversation, result.replies()));
			return all;
		});
		outbound.dispatch(sent);
	}

	/** Encerra a conversa e cancela a execução (painel, "reiniciar" do simulador). */
	public void close(UUID conversationId, UUID userId, String note) {
		transactions.executeWithoutResult(t -> {
			Conversation conversation = lock(conversationId);
			if (!conversation.isOpen()) {
				return;
			}
			executions.findByConversationIdAndStatus(conversationId, ExecutionStatus.ACTIVE)
					.forEach(e -> e.setStatus(ExecutionStatus.CANCELLED));
			conversation.close(Instant.now());
			outbound.record(conversation, new Outbound.Plain(note != null ? note : "Conversa encerrada."),
					Sender.system(userId));
		});
	}

	private Conversation lock(UUID conversationId) {
		return conversations.lockById(conversationId).orElseThrow();
	}

	private AutomationExecution active(UUID conversationId) {
		return executions.findByConversationIdAndStatus(conversationId, ExecutionStatus.ACTIVE).stream().findFirst()
				.orElse(null);
	}

	private static UUID uuidOrNull(String value) {
		return value != null && UUID_FORMAT.matcher(value).matches() ? UUID.fromString(value) : null;
	}
}
