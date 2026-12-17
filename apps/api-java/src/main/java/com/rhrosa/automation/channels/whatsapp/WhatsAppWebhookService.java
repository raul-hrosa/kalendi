package com.rhrosa.automation.channels.whatsapp;

import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.automation.InboundMessage;
import com.rhrosa.automation.automation.InboundMessages;
import com.rhrosa.automation.automation.Received;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.conversations.ChannelAccount;
import com.rhrosa.automation.conversations.ChannelAccountRepository;
import com.rhrosa.automation.conversations.ChannelType;
import com.rhrosa.automation.conversations.DeliveryStatus;
import com.rhrosa.automation.conversations.Message;
import com.rhrosa.automation.conversations.MessageDirection;
import com.rhrosa.automation.conversations.MessageRepository;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.usage.BillableCategory;
import com.rhrosa.automation.usage.UsageMeter;

import tools.jackson.databind.JsonNode;

/**
 * Processa o corpo do webhook já autenticado (spec 4.5): mensagens vão para {@link InboundMessages}; status
 * atualizam a mensagem e o contador de consumo. Não há empresa no contexto da chamada, então cada evento roda no
 * tenant do canal que a Meta indicou.
 */
@Service
public class WhatsAppWebhookService {

	private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookService.class);
	/** Procura do status: uma vez agora, uma depois da espera, e mais uma se perder a corrida. */
	private static final int STATUS_ATTEMPTS = 3;

	private final ChannelAccountRepository channels;
	private final TenantRepository tenants;
	private final MessageRepository messages;
	private final InboundMessages inbound;
	private final UsageMeter usage;
	private final TransactionTemplate transactions;
	private final ExecutorService executor;
	private final Set<CompletableFuture<?>> inFlight = ConcurrentHashMap.newKeySet();
	/**
	 * Espera antes de procurar de novo um status cuja mensagem ainda não foi gravada: a Meta pode avisar {@code sent}
	 * antes de o envio terminar de gravar o wamid.
	 */
	private volatile long statusRetryDelayMs = 1_500;

	WhatsAppWebhookService(ChannelAccountRepository channels, TenantRepository tenants, MessageRepository messages,
			InboundMessages inbound, UsageMeter usage, TransactionTemplate transactions,
			ExecutorService conversationExecutor) {
		this.channels = channels;
		this.tenants = tenants;
		this.messages = messages;
		this.inbound = inbound;
		this.usage = usage;
		this.transactions = transactions;
		this.executor = conversationExecutor;
	}

	public void setStatusRetryDelayMs(long delay) {
		this.statusRetryDelayMs = delay;
	}

	/** Agenda o processamento sem bloquear quem chamou. Erros vão só para o log. */
	void enqueue(JsonNode payload) {
		track(CompletableFuture.runAsync(() -> {
			try {
				handle(payload);
			}
			catch (RuntimeException e) {
				log.error("Falha ao processar webhook do WhatsApp", e);
			}
		}, executor));
	}

	/** Termina quando todo o trabalho em andamento (inclusive a resposta do bot) acabar. */
	public void drain() {
		while (!inFlight.isEmpty()) {
			CompletableFuture.allOf(inFlight.toArray(CompletableFuture[]::new)).exceptionally(e -> null).join();
		}
	}

	private record Account(UUID id, UUID tenantId, ZoneId timezone) {
	}

	void handle(JsonNode payload) {
		Map<String, java.util.Optional<Account>> accounts = new java.util.HashMap<>();
		for (WhatsAppWebhooks.Event event : WhatsAppWebhooks.parse(payload)) {
			var account = accounts.computeIfAbsent(event.phoneNumberId(), this::findAccount);
			if (account.isEmpty()) {
				log.warn("Webhook do WhatsApp para número sem canal ativo; ignorado (phoneNumberId={})", event.phoneNumberId());
				continue;
			}
			try {
				switch (event) {
					case WhatsAppWebhooks.Inbound m -> onMessage(account.get(), m);
					case WhatsAppWebhooks.Status s -> onStatus(account.get(), s);
				}
			}
			catch (RuntimeException e) {
				// um evento com problema não impede os seguintes do mesmo lote
				log.error("Falha ao processar evento do WhatsApp (wamid={}, tenantId={})", event.wamid(),
						account.get().tenantId(), e);
			}
		}
	}

	private java.util.Optional<Account> findAccount(String phoneNumberId) {
		return channels.findActive(ChannelType.WHATSAPP_CLOUD, phoneNumberId).flatMap(c -> tenants.findById(c.getTenantId())
				.map(t -> new Account(c.getId(), c.getTenantId(), ZoneId.of(t.getTimezone()))));
	}

	private void onMessage(Account account, WhatsAppWebhooks.Inbound event) {
		Received received = inbound.receive(new InboundMessage(account.id(), event.from(), event.input(), event.wamid()));
		track(received.processed());
	}

	/** O que o status precisa da mensagem, lido de uma vez. */
	private record Snapshot(UUID id, DeliveryStatus status, UUID channelAccountId) {
	}

	private void onStatus(Account account, WhatsAppWebhooks.Status event) {
		TenantContext.runAs(account.tenantId(), () -> {
			for (int attempt = 0; attempt < STATUS_ATTEMPTS; attempt++) {
				Snapshot snapshot = transactions.execute(t -> messages.findByExternalId(event.wamid(), MessageDirection.OUTBOUND)
						.map(WhatsAppWebhookService::snapshot).orElse(null));
				if (snapshot == null) {
					if (attempt == 0) {
						pause(statusRetryDelayMs);
						continue;
					}
					log.warn("Status do WhatsApp para mensagem desconhecida; ignorado (wamid={}, tenantId={})", event.wamid(),
							account.tenantId());
					return;
				}
				if (event.status() == DeliveryStatus.FAILED) {
					log.error("WhatsApp informou falha na entrega (wamid={}, tenantId={}, erros={})", event.wamid(),
							account.tenantId(), event.errors());
				}
				if (!canTransition(snapshot.status(), event.status())) {
					return;
				}
				if (apply(account, event, snapshot)) {
					return;
				}
				// perdeu a corrida para outro webhook: reavalia com o status novo
			}
		});
	}

	private static Snapshot snapshot(Message m) {
		return new Snapshot(m.getId(), m.getDeliveryStatus(), m.getConversation().getChannelAccount().getId());
	}

	/** Troca o status (compare-and-set) e, na primeira entrega, soma o consumo. {@code false}: outro webhook chegou antes. */
	private boolean apply(Account account, WhatsAppWebhooks.Status event, Snapshot snapshot) {
		// primeira vez que a mensagem conta como entregue (READ implica entrega)
		boolean firstDelivery = !isDelivered(snapshot.status()) && isDelivered(event.status());
		return Boolean.TRUE.equals(transactions.execute(t -> {
			int changed = firstDelivery
					// sem templates, tudo que sai é resposta dentro da janela de 24h
					? messages.transitionBilled(snapshot.id(), snapshot.status(), event.status(), BillableCategory.SERVICE)
					: messages.transition(snapshot.id(), snapshot.status(), event.status());
			if (changed == 0) {
				return false;
			}
			if (firstDelivery) {
				usage.countDelivery(account.tenantId(), snapshot.channelAccountId(),
						UsageMeter.period(event.at(), account.timezone()), BillableCategory.SERVICE);
			}
			return true;
		}));
	}

	private static boolean isDelivered(DeliveryStatus status) {
		return status == DeliveryStatus.DELIVERED || status == DeliveryStatus.READ;
	}

	/** Ordem dos status: um evento atrasado não faz o status voltar (READ não vira DELIVERED). */
	private static int rank(DeliveryStatus status) {
		return switch (status) {
			case PENDING -> 0;
			case SENT, FAILED -> 1;
			case DELIVERED -> 2;
			case READ -> 3;
		};
	}

	/** Pode trocar {@code from} por {@code to}? FAILED só substitui PENDING/SENT; nada substitui READ. */
	static boolean canTransition(DeliveryStatus from, DeliveryStatus to) {
		if (from == to) {
			return false;
		}
		if (to == DeliveryStatus.FAILED) {
			return from == DeliveryStatus.PENDING || from == DeliveryStatus.SENT;
		}
		return rank(to) > rank(from);
	}

	private static void pause(long millis) {
		if (millis <= 0) {
			return;
		}
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void track(CompletableFuture<?> task) {
		// quem cria a tarefa já registra os erros no log; aqui só acompanhamos o fim
		CompletableFuture<?> tracked = task.exceptionally(e -> null);
		inFlight.add(tracked);
		tracked.whenComplete((r, e) -> inFlight.remove(tracked));
	}
}
