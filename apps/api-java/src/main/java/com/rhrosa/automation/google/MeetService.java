package com.rhrosa.automation.google;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentModality;
import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.google.GoogleCalendar.AuthRevoked;
import com.rhrosa.automation.google.GoogleCalendar.EventGone;
import com.rhrosa.automation.google.GoogleCalendar.When;
import com.rhrosa.automation.tenant.TenantRepository;

/**
 * Eventos do Google Agenda com link do Meet, um por sessão online confirmada (spec 7.6). Nada aqui lança: uma falha
 * do Google nunca desfaz a ação do psicólogo. Cada método abre o tenant que recebe e não segura transação durante a
 * chamada ao Google, então roda igual numa requisição ou numa tarefa de fundo.
 */
@Service
public class MeetService {

	public enum Ensure { CREATED, SKIPPED, FAILED }

	private static final Logger log = LoggerFactory.getLogger(MeetService.class);
	/** Quantos eventos criar ou apagar ao mesmo tempo, para não estourar o limite de uso do Google. */
	private static final int CONCURRENCY = 3;
	private static final int BACKFILL_LIMIT = 200;

	private final ObjectProvider<GoogleCalendar> calendar;
	private final GoogleConnectionService connection;
	private final AppointmentRepository appointments;
	private final TenantRepository tenants;
	private final TransactionTemplate transactions;
	private final ExecutorService executor;
	/** Sessões cujo evento está sendo criado agora: evita criar o mesmo evento duas vezes. */
	private final Set<UUID> inflight = ConcurrentHashMap.newKeySet();

	MeetService(ObjectProvider<GoogleCalendar> calendar, GoogleConnectionService connection,
			AppointmentRepository appointments, TenantRepository tenants, TransactionTemplate transactions,
			ExecutorService conversationExecutor) {
		this.calendar = calendar;
		this.connection = connection;
		this.appointments = appointments;
		this.tenants = tenants;
		this.transactions = transactions;
		this.executor = conversationExecutor;
	}

	/** A sessão que o evento precisa: horários e o que decide se ela merece um link. */
	private record Session(Instant startsAt, Instant endsAt, AppointmentStatus status, AppointmentModality modality,
			String meetUrl, String googleEventId) {

		static Session of(Appointment a) {
			return new Session(a.getScheduledAt(), a.getEndsAt(), a.getStatus(), a.getModality(), a.getMeetUrl(),
					a.getGoogleEventId());
		}
	}

	private Session read(UUID tenantId, UUID appointmentId) {
		return TenantContext.runAs(tenantId, () -> transactions.execute(t -> appointments.findById(appointmentId)
				.map(Session::of).orElse(null)));
	}

	private String timezone(UUID tenantId) {
		return tenants.findById(tenantId).orElseThrow().getTimezone();
	}

	/** Cria o evento e grava o link, se a sessão é online, confirmada, sem link e a conta está conectada. */
	public Ensure ensureLink(UUID tenantId, UUID appointmentId) {
		GoogleCalendar google = calendar.getIfAvailable();
		if (google == null || !inflight.add(appointmentId)) {
			return Ensure.SKIPPED;
		}
		try {
			Session s = read(tenantId, appointmentId);
			if (s == null || s.status() != AppointmentStatus.CONFIRMED || s.modality() != AppointmentModality.ONLINE
					|| s.meetUrl() != null || s.googleEventId() != null) {
				return Ensure.SKIPPED;
			}
			Optional<String> refresh = connection.load(tenantId);
			if (refresh.isEmpty()) {
				return Ensure.SKIPPED;
			}
			GoogleCalendar.Created created;
			try {
				created = google.createMeetEvent(refresh.get(), new When(s.startsAt(), s.endsAt(), timezone(tenantId)),
						appointmentId.toString());
			}
			catch (GoogleCalendar.GoogleException e) {
				handleFailure(tenantId, e);
				return Ensure.FAILED;
			}
			int saved = TenantContext.runAs(tenantId, () -> transactions.execute(t -> appointments.attachMeet(appointmentId,
					created.meetUrl(), created.eventId(), AppointmentStatus.CONFIRMED)));
			if (saved == 1) {
				return Ensure.CREATED;
			}
			// alguém colou um link à mão enquanto o Google respondia: o evento criado sobra e é apagado
			try {
				google.deleteEvent(refresh.get(), created.eventId());
			}
			catch (RuntimeException ignored) {
				// fica um evento solto no Google, sem apontar para a sessão
			}
			return Ensure.SKIPPED;
		}
		catch (RuntimeException e) {
			log.warn("Meet: falha ao criar o link da sessão {}: {}", appointmentId, e.getMessage());
			return Ensure.FAILED;
		}
		finally {
			inflight.remove(appointmentId);
		}
	}

	/** O horário da sessão mudou: acompanha o evento. Evento que sumiu do Google limpa o link. */
	public void onMoved(UUID tenantId, UUID appointmentId) {
		GoogleCalendar google = calendar.getIfAvailable();
		if (google == null) {
			return;
		}
		try {
			Session s = read(tenantId, appointmentId);
			if (s == null || s.googleEventId() == null) {
				return;
			}
			Optional<String> refresh = connection.load(tenantId);
			if (refresh.isEmpty()) {
				return;
			}
			try {
				google.moveEvent(refresh.get(), s.googleEventId(), new When(s.startsAt(), s.endsAt(), timezone(tenantId)));
			}
			catch (EventGone e) {
				TenantContext.runAs(tenantId, () -> transactions.executeWithoutResult(t -> appointments.clearMeet(appointmentId)));
			}
			catch (GoogleCalendar.GoogleException e) {
				handleFailure(tenantId, e);
			}
		}
		catch (RuntimeException e) {
			log.warn("Meet: falha ao mover o evento da sessão {}: {}", appointmentId, e.getMessage());
		}
	}

	/** Sessão cancelada: apaga o evento e limpa o link. */
	public void onCancelled(UUID tenantId, UUID appointmentId) {
		release(tenantId, appointmentId, true);
	}

	/**
	 * Apaga o evento que criamos. {@code clearLink = false} mantém o {@code meetUrl} (o psicólogo colou um link
	 * próprio, que passa a valer no lugar do automático).
	 */
	public void release(UUID tenantId, UUID appointmentId, boolean clearLink) {
		try {
			Session s = read(tenantId, appointmentId);
			if (s == null || s.googleEventId() == null) {
				return;
			}
			Runnable clear = () -> TenantContext.runAs(tenantId, () -> transactions.executeWithoutResult(
					t -> {
						if (clearLink) {
							appointments.clearMeet(appointmentId);
						}
						else {
							appointments.clearEventKeepingLink(appointmentId);
						}
					}));
			GoogleCalendar google = calendar.getIfAvailable();
			Optional<String> refresh = google == null ? Optional.empty() : connection.load(tenantId);
			if (google == null || refresh.isEmpty()) {
				// sem como apagar: o evento fica no Google, mas deixamos de apontar para ele
				clear.run();
				return;
			}
			try {
				google.deleteEvent(refresh.get(), s.googleEventId());
			}
			catch (GoogleCalendar.GoogleException e) {
				handleFailure(tenantId, e);
				if (!(e instanceof AuthRevoked)) {
					return; // temporário: a referência fica e a próxima ação tenta de novo
				}
			}
			clear.run();
		}
		catch (RuntimeException e) {
			log.warn("Meet: falha ao apagar o evento da sessão {}: {}", appointmentId, e.getMessage());
		}
	}

	/**
	 * Apaga os eventos de várias sessões canceladas, 3 por vez, em segundo plano. Dentro de uma transação, só
	 * começa depois do commit (se ela desfizer, nada é apagado do Google).
	 */
	public void releaseManyAfterCommit(UUID tenantId, Collection<UUID> ids) {
		if (ids.isEmpty() || calendar.getIfAvailable() == null) {
			return;
		}
		Runnable work = () -> executor.execute(() -> forEachLimited(ids, id -> onCancelled(tenantId, id)));
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					work.run();
				}
			});
		}
		else {
			work.run();
		}
	}

	/** Ao conectar a conta: as sessões futuras online confirmadas que já existiam ganham o link. */
	@EventListener
	void onConnected(GoogleConnected event) {
		executor.execute(() -> {
			try {
				backfillAll(event.tenantId());
			}
			catch (RuntimeException e) {
				log.warn("Meet: falha ao completar os links da empresa {}: {}", event.tenantId(), e.getMessage());
			}
		});
	}

	void backfillAll(UUID tenantId) {
		if (calendar.getIfAvailable() == null || connection.load(tenantId).isEmpty()) {
			return;
		}
		List<UUID> ids = TenantContext.runAs(tenantId, () -> transactions.execute(t -> appointments.idsMissingMeet(
				AppointmentStatus.CONFIRMED, AppointmentModality.ONLINE, Instant.now(), PageRequest.of(0, BACKFILL_LIMIT))));
		forEachLimited(ids, id -> ensureLink(tenantId, id));
	}

	/** Roda a tarefa para cada id, com no máximo {@link #CONCURRENCY} ao mesmo tempo, e espera todas terminarem. */
	private void forEachLimited(Collection<UUID> ids, java.util.function.Consumer<UUID> task) {
		Semaphore permits = new Semaphore(CONCURRENCY);
		List<java.util.concurrent.CompletableFuture<Void>> all = ids.stream().map(id -> java.util.concurrent.CompletableFuture
				.runAsync(() -> {
					permits.acquireUninterruptibly();
					try {
						task.accept(id);
					}
					finally {
						permits.release();
					}
				}, executor)).toList();
		all.forEach(f -> {
			try {
				f.join();
			}
			catch (RuntimeException e) {
				log.warn("Meet: tarefa em segundo plano falhou: {}", e.getMessage());
			}
		});
	}

	private void handleFailure(UUID tenantId, GoogleCalendar.GoogleException e) {
		if (e instanceof AuthRevoked) {
			connection.markBroken(tenantId);
			log.warn("Google Agenda: acesso recusado; conexão da empresa {} marcada como quebrada", tenantId);
		}
		else {
			log.warn("Google Agenda: {}", e.getMessage());
		}
	}
}
