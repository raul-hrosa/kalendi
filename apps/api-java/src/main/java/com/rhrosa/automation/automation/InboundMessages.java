package com.rhrosa.automation.automation;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.contacts.Contact;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.conversations.ChannelAccount;
import com.rhrosa.automation.conversations.ChannelAccountRepository;
import com.rhrosa.automation.conversations.Conversation;
import com.rhrosa.automation.conversations.ConversationMode;
import com.rhrosa.automation.conversations.ConversationRepository;
import com.rhrosa.automation.conversations.ConversationStatus;
import com.rhrosa.automation.conversations.DeliveryStatus;
import com.rhrosa.automation.conversations.Message;
import com.rhrosa.automation.conversations.MessageDirection;
import com.rhrosa.automation.conversations.MessageRepository;
import com.rhrosa.automation.conversations.SenderType;

/**
 * Porta de entrada de todos os canais (spec 4.3): acha ou cria o contato e a conversa, grava a mensagem e, se a
 * conversa está com o bot, manda o runner processá-la. Mensagens da mesma conversa são processadas na ordem de
 * chegada nesta instância; entre instâncias, a trava da conversa no banco garante que uma por vez.
 */
@Service
public class InboundMessages {

	private static final Logger log = LoggerFactory.getLogger(InboundMessages.class);
	/** Tentativas quando duas mensagens do mesmo contato criam o mesmo cadastro ao mesmo tempo. */
	private static final int MAX_ATTEMPTS = 3;

	private final ChannelAccountRepository channels;
	private final ContactRepository contacts;
	private final ConversationRepository conversations;
	private final MessageRepository messages;
	private final AutomationRunner runner;
	private final TransactionTemplate transactions;
	private final ExecutorService executor;
	/** Fim da fila de cada conversa: a próxima tarefa espera por ele. */
	private final Map<UUID, CompletableFuture<Void>> queues = new ConcurrentHashMap<>();

	InboundMessages(ChannelAccountRepository channels, ContactRepository contacts,
			ConversationRepository conversations, MessageRepository messages, AutomationRunner runner,
			TransactionTemplate transactions, ExecutorService conversationExecutor) {
		this.channels = channels;
		this.contacts = contacts;
		this.conversations = conversations;
		this.messages = messages;
		this.runner = runner;
		this.transactions = transactions;
		this.executor = conversationExecutor;
	}

	public Received receive(InboundMessage message) {
		ChannelAccount account = channels.findById(message.channelAccountId())
				.orElseThrow(() -> new IllegalArgumentException("Canal não encontrado"));
		if (!account.isActive()) {
			throw new IllegalStateException("Canal inativo");
		}
		UUID tenantId = account.getTenantId();
		Saved saved = TenantContext.runAs(tenantId, () -> save(message));
		CompletableFuture<Void> processed = saved.mode() == ConversationMode.BOT && saved.messageId() != null
				? enqueue(saved.conversationId(), () -> TenantContext.runAs(tenantId,
						() -> runner.handle(saved.conversationId(), message.input())))
				: CompletableFuture.completedFuture(null);
		return new Received(tenantId, saved.conversationId(), saved.messageId(), saved.messageId() == null, processed);
	}

	private record Saved(UUID conversationId, ConversationMode mode, UUID messageId) {
	}

	private Saved save(InboundMessage message) {
		for (int attempt = 1;; attempt++) {
			try {
				return transactions.execute(t -> saveOnce(message));
			}
			catch (DataIntegrityViolationException e) {
				// outra mensagem do mesmo contato criou o cadastro, a conversa ou esta mesma mensagem antes de nós
				if (attempt >= MAX_ATTEMPTS) {
					throw e;
				}
			}
		}
	}

	private Saved saveOnce(InboundMessage message) {
		Contact contact = contacts.findByPhone(message.from()).stream().findFirst()
				.orElseGet(() -> contacts.save(new Contact(null, message.from())));
		ChannelAccount channel = channels.getReferenceById(message.channelAccountId());
		Conversation conversation = conversations
				.findOpen(contact.getId(), channel.getId(), ConversationStatus.OPEN)
				.orElseGet(() -> conversations.saveAndFlush(new Conversation(contact, channel)));
		if (message.externalId() != null
				&& messages.existsByConversationIdAndExternalId(conversation.getId(), message.externalId())) {
			// o provedor reentregou a mesma mensagem (mesmo external_id): já está guardada
			return new Saved(conversation.getId(), conversation.getMode(), null);
		}
		Message saved = messages.saveAndFlush(new Message(conversation, MessageDirection.INBOUND, SenderType.CONTACT,
				null, message.input().messageType(), message.input().content(), message.input().payload(),
				message.externalId(), DeliveryStatus.DELIVERED));
		conversation.receivedAt(Instant.now());
		return new Saved(conversation.getId(), conversation.getMode(), saved.getId());
	}

	private CompletableFuture<Void> enqueue(UUID conversationId, Runnable task) {
		CompletableFuture<Void> next = queues.compute(conversationId, (id, previous) -> {
			CompletableFuture<Void> tail = previous == null ? CompletableFuture.completedFuture(null) : previous;
			return tail.thenRunAsync(() -> {
				try {
					task.run();
				}
				catch (RuntimeException e) {
					log.error("Falha ao processar a mensagem da conversa {}", conversationId, e);
				}
			}, executor);
		});
		next.whenComplete((r, e) -> queues.remove(conversationId, next));
		return next;
	}
}
