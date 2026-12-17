package com.rhrosa.automation.messaging;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.conversations.ChannelType;
import com.rhrosa.automation.conversations.Conversation;
import com.rhrosa.automation.conversations.DeliveryStatus;
import com.rhrosa.automation.conversations.Message;
import com.rhrosa.automation.conversations.MessageDirection;
import com.rhrosa.automation.conversations.MessageRepository;
import com.rhrosa.automation.conversations.SenderType;
import com.rhrosa.automation.engine.Outbound;

/**
 * Saída única para bot, atendente e sistema (spec 4.3). {@link #record} grava a mensagem como PENDING dentro da
 * transação de quem a gerou; {@link #dispatch}, depois do commit, chama o canal e atualiza o status. Mensagens do
 * sistema não vão ao canal (só aparecem no painel).
 */
@Service
public class OutboundMessages {

	private static final Logger log = LoggerFactory.getLogger(OutboundMessages.class);

	/** Janela de atendimento do WhatsApp: texto livre só até 24h após a última mensagem do contato. */
	public static final Duration WHATSAPP_WINDOW = Duration.ofHours(24);

	private static final long[] DEFAULT_RETRY_DELAYS_MS = { 500, 2_000, 5_000 };

	private final MessageRepository messages;
	private final UserRepository users;
	private final ChannelRegistry channels;
	private final TransactionTemplate transactions;
	/** Esperas entre tentativas; os testes trocam por zero. */
	private volatile long[] retryDelaysMs = DEFAULT_RETRY_DELAYS_MS;

	OutboundMessages(MessageRepository messages, UserRepository users, ChannelRegistry channels,
			TransactionTemplate transactions) {
		this.messages = messages;
		this.users = users;
		this.channels = channels;
		this.transactions = transactions;
	}

	/** Esperas entre tentativas de envio (os testes usam zero). */
	public void setRetryDelaysMs(long... delays) {
		this.retryDelaysMs = delays;
	}

	/** Fim da janela de 24h do WhatsApp, ou nulo em canais sem janela ou sem mensagem do contato. */
	public static Instant replyWindowEnd(Conversation conversation) {
		if (conversation.getChannelAccount().getChannelType() != ChannelType.WHATSAPP_CLOUD
				|| conversation.getLastInboundAt() == null) {
			return null;
		}
		return conversation.getLastInboundAt().plus(WHATSAPP_WINDOW);
	}

	/** Grava dentro de uma transação já aberta e devolve o id. Depois do commit, chame {@link #dispatch}. */
	public UUID record(Conversation conversation, Outbound content, Sender sender) {
		// O bot só fala em resposta ao contato, então está sempre dentro da janela.
		if (sender.type() == SenderType.HUMAN) {
			assertWindowOpen(conversation);
		}
		DeliveryStatus status = sender.type() == SenderType.SYSTEM ? DeliveryStatus.SENT : DeliveryStatus.PENDING;
		Message message = messages.save(new Message(conversation, MessageDirection.OUTBOUND, sender.type(),
				sender.userId() == null ? null : users.getReferenceById(sender.userId()), OutboundFormat.type(content),
				OutboundFormat.plainText(content), OutboundFormat.payload(content), null, status));
		conversation.touch(Instant.now());
		return message.getId();
	}

	/** Spec 4.5, janela de 24h: recusa a mensagem do atendente antes de gravar. */
	private static void assertWindowOpen(Conversation conversation) {
		if (conversation.getChannelAccount().getChannelType() != ChannelType.WHATSAPP_CLOUD) {
			return;
		}
		Instant end = replyWindowEnd(conversation);
		if (end == null || Instant.now().isAfter(end)) {
			throw windowClosed();
		}
	}

	public static AppException windowClosed() {
		return new AppException(ErrorCode.WINDOW_CLOSED,
				"Sem mensagem do contato há mais de 24h: só é possível enviar template",
				HttpStatus.CONFLICT, null);
	}

	/** Envia pelo canal as mensagens gravadas, na ordem. Uma falha não impede as seguintes. */
	public void dispatch(List<UUID> messageIds) {
		messageIds.forEach(this::dispatchOne);
	}

	private void dispatchOne(UUID messageId) {
		Delivery delivery = transactions.execute(t -> messages.findForDelivery(messageId).map(Delivery::of)
				.orElseThrow());
		if (delivery.status() != DeliveryStatus.PENDING) {
			return;
		}
		var adapter = channels.find(delivery.target().channelType());
		for (int attempt = 0;; attempt++) {
			try {
				if (adapter.isEmpty()) {
					throw new ChannelSendException("Canal sem adaptador: " + delivery.target().channelType(), false);
				}
				var result = adapter.get().send(delivery.target().target(), delivery.content());
				finish(messageId, DeliveryStatus.SENT, result.externalId());
				return;
			}
			catch (ChannelSendException e) {
				long[] delays = retryDelaysMs;
				if (e.isRetryable() && attempt < delays.length) {
					pause(delays[attempt]);
					continue;
				}
				log.error("Falha ao enviar a mensagem {} pelo canal: {}", messageId, e.getMessage());
				finish(messageId, DeliveryStatus.FAILED, null);
				return;
			}
		}
	}

	private void finish(UUID messageId, DeliveryStatus status, String externalId) {
		transactions.executeWithoutResult(t -> {
			Message message = messages.findById(messageId).orElseThrow();
			message.setDeliveryStatus(status);
			if (externalId != null) {
				message.setExternalId(externalId);
			}
		});
	}

	private static void pause(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** O que o envio precisa, lido numa transação curta (o envio em si não segura transação aberta). */
	private record Delivery(DeliveryStatus status, Outbound content, Dest target) {

		record Dest(ChannelType channelType, ChannelAdapter.Target target) {
		}

		static Delivery of(Message m) {
			Conversation c = m.getConversation();
			var channel = c.getChannelAccount();
			return new Delivery(m.getDeliveryStatus(), OutboundFormat.fromPayload(m.getPayload()),
					new Dest(channel.getChannelType(), new ChannelAdapter.Target(channel.getTenantId(), c.getId(),
							channel.getId(), channel.getExternalId(), channel.getConfig(),
							c.getContact().getPhone())));
		}
	}
}
