package com.rhrosa.automation.appointments;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {

	String VIEW = "select a from Appointment a join fetch a.contact join fetch a.service ";

	@Query(VIEW + "where a.id = :id")
	Optional<Appointment> findViewById(@Param("id") UUID id);

	/** Agenda por período: contato e serviço já carregados (uma consulta só), em ordem de horário. */
	@Query(VIEW + "where a.scheduledAt >= :from and a.scheduledAt < :to "
			+ "and a.status in :statuses and (:paid is null or a.paid = :paid) "
			+ "order by a.scheduledAt asc, a.id asc")
	List<Appointment> findWindow(@Param("from") Instant from, @Param("to") Instant to,
			@Param("statuses") List<AppointmentStatus> statuses, @Param("paid") Boolean paid, Pageable page);

	// ───────────── indicadores (visão geral e dashboard) ─────────────

	/** Quantas sessões de cada estado, numa consulta só. */
	interface StatusCount {
		AppointmentStatus getStatus();

		long getTotal();
	}

	/** Horário e estado de uma sessão, sem carregar o resto (para agrupar por semana). */
	interface Slot {
		Instant getAt();

		AppointmentStatus getStatus();
	}

	/** Quantidade e soma dos preços, para o financeiro. */
	interface Money {
		long getTotal();

		java.math.BigDecimal getAmount();
	}

	/** Sessões de verdade no período: fora as inativas e os pedidos ainda pendentes. */
	@Query("select count(a) from Appointment a where a.scheduledAt >= :from and a.scheduledAt < :to "
			+ "and a.status not in :excluded")
	long countExcluding(@Param("from") Instant from, @Param("to") Instant to,
			@Param("excluded") Collection<AppointmentStatus> excluded);

	@Query("select a.status as status, count(a) as total from Appointment a where a.status in :statuses "
			+ "and a.scheduledAt >= :from and a.scheduledAt <= :to group by a.status")
	List<StatusCount> countByStatus(@Param("statuses") Collection<AppointmentStatus> statuses,
			@Param("from") Instant from, @Param("to") Instant to);

	@Query("select a.scheduledAt as at, a.status as status from Appointment a where a.status in :statuses "
			+ "and a.scheduledAt >= :from and a.scheduledAt < :to")
	List<Slot> findSlots(@Param("statuses") Collection<AppointmentStatus> statuses, @Param("from") Instant from,
			@Param("to") Instant to);

	/** Próximas sessões de um estado a partir de um instante, em ordem de horário. */
	@Query(VIEW + "where a.status = :status and a.scheduledAt >= :from order by a.scheduledAt asc, a.id asc")
	List<Appointment> findFrom(@Param("status") AppointmentStatus status, @Param("from") Instant from,
			Pageable page);

	@Query(VIEW + "where a.status = :status order by a.createdAt asc, a.id asc")
	List<Appointment> findOldestByStatus(@Param("status") AppointmentStatus status, Pageable page);

	long countByStatus(AppointmentStatus status);

	long countByContactIdAndStatus(UUID contactId, AppointmentStatus status);

	/** Próximas sessões do paciente (pelo e-mail do cadastro, sem diferenciar maiúsculas), da mais próxima para a mais distante. */
	@Query("select a from Appointment a join fetch a.contact c where a.status in :statuses and a.scheduledAt >= :from "
			+ "and lower(c.email) = lower(:email) order by a.scheduledAt asc, a.id asc")
	List<Appointment> findUpcomingByEmail(@Param("email") String email, @Param("from") Instant from,
			@Param("statuses") Collection<AppointmentStatus> statuses, org.springframework.data.domain.Pageable page);

	long countByStatusAndScheduledAtAfter(AppointmentStatus status, Instant after);

	long countBySourceAndCreatedAtBetween(AppointmentSource source, Instant from, Instant to);

	/** Quando e por onde as sessões do período foram criadas (para agrupar por dia local). */
	interface Created {
		Instant getAt();

		AppointmentSource getSource();
	}

	@Query("select a.createdAt as at, a.source as source from Appointment a where a.createdAt >= :from "
			+ "and a.createdAt < :to")
	List<Created> createdBetween(@Param("from") Instant from, @Param("to") Instant to);

	/**
	 * Valor e quantidade de um estado, com filtros opcionais de pagamento e período. Os filtros vêm com um indicador
	 * (em vez de parâmetro nulo) para o Postgres sempre saber o tipo.
	 */
	@Query("select count(a) as total, coalesce(sum(coalesce(a.price, c.sessionPrice, s.price, 0)), 0) as amount "
			+ "from Appointment a join a.service s join a.contact c where a.status = :status and (:byPaid = false or a.paid = :paid) "
			+ "and a.scheduledAt >= :from and a.scheduledAt < :to")
	Money sumOf(@Param("status") AppointmentStatus status, @Param("byPaid") boolean byPaid,
			@Param("paid") boolean paid, @Param("from") Instant from, @Param("to") Instant to);

	/** Agendamentos ativos que encostam em [from, to): a agenda é única por empresa. */
	@Query("select a from Appointment a where a.status not in :inactive and a.scheduledAt < :to and a.endsAt > :from")
	List<Appointment> findBusy(@Param("from") Instant from, @Param("to") Instant to,
			@Param("inactive") List<AppointmentStatus> inactive);

	/** As últimas sessões de um paciente (mais recentes primeiro). */
	@Query(VIEW + "where a.contact.id = :contactId order by a.scheduledAt desc, a.id desc")
	List<Appointment> findRecentByContact(@Param("contactId") UUID contactId, Pageable page);

	/** Todas as sessões de um paciente, em ordem de horário (exportação). */
	@Query(VIEW + "where a.contact.id = :contactId order by a.scheduledAt asc, a.id asc")
	List<Appointment> findAllByContact(@Param("contactId") UUID contactId);

	/** Totais por paciente numa consulta só, para uma página da lista de contatos. */
	@Query("select new com.rhrosa.automation.appointments.ContactStats(a.contact.id, count(a), "
			+ "sum(case when a.status = :completed then 1L else 0L end), "
			+ "min(case when a.status = :confirmed and a.scheduledAt > :now then a.scheduledAt end), "
			+ "sum(case when a.status = :completed and a.paid = false then 1L else 0L end), "
			+ "sum(case when a.status = :completed and a.paid = false then coalesce(a.price, c.sessionPrice, s.price, 0) "
			+ "else 0 end)) from Appointment a join a.service s join a.contact c where a.contact.id in :ids "
			+ "group by a.contact.id")
	List<ContactStats> statsFor(@Param("ids") Collection<UUID> ids, @Param("now") Instant now,
			@Param("completed") AppointmentStatus completed, @Param("confirmed") AppointmentStatus confirmed);

	/**
	 * Expira os pedidos pendentes sem resposta: passadas 48 horas, ou quando o horário pedido já começou (não se
	 * confirma sessão no passado). Quem lê a agenda chama isto antes; não há tarefa em segundo plano.
	 *
	 * <p>Os estados vão como parâmetros: o Hibernate renderiza literais de enum como {@code 'X'::AppointmentStatus},
	 * sem aspas, e o Postgres procuraria o tipo {@code appointmentstatus} (o real é {@code "AppointmentStatus"}).
	 */
	/** Apaga o texto livre das sessões do paciente (anotações, motivo de cancelamento, conversa de origem). */
	@Modifying
	@Query("update Appointment a set a.notes = null, a.conversationId = null, a.cancelReason = null, "
			+ "a.updatedAt = :now where a.contact.id = :contactId")
	int scrubFreeText(@Param("contactId") UUID contactId, @Param("now") Instant now);

	/** Cancela as sessões futuras e confirmadas de uma série; devolve quantas eram. */
	@Modifying
	@Query("update Appointment a set a.status = :cancelled, a.cancelledAt = :now, a.cancelReason = :reason, "
			+ "a.updatedAt = :now where a.seriesId = :seriesId and a.status = :confirmed and a.scheduledAt > :now")
	int cancelFutureOfSeries(@Param("seriesId") UUID seriesId, @Param("now") Instant now,
			@Param("cancelled") AppointmentStatus cancelled, @Param("confirmed") AppointmentStatus confirmed,
			@Param("reason") String reason);

	/** Cancela as sessões futuras ainda ativas do paciente; devolve quantas eram. */
	@Modifying
	@Query("update Appointment a set a.status = :cancelled, a.cancelledAt = :now, a.cancelReason = :reason, "
			+ "a.updatedAt = :now where a.contact.id = :contactId and a.status in :active and a.scheduledAt > :now")
	int cancelFuture(@Param("contactId") UUID contactId, @Param("now") Instant now,
			@Param("cancelled") AppointmentStatus cancelled, @Param("active") Collection<AppointmentStatus> active,
			@Param("reason") String reason);

	// ───────────── Google Meet ─────────────

	/** Grava o evento e o link só se ninguém colou um link à mão enquanto o Google respondia. */
	@Modifying
	@Query("update Appointment a set a.meetUrl = :url, a.googleEventId = :event where a.id = :id and a.meetUrl is null "
			+ "and a.googleEventId is null and a.status = :status")
	int attachMeet(@Param("id") UUID id, @Param("url") String url, @Param("event") String event,
			@Param("status") AppointmentStatus status);

	/** O evento foi apagado (ou sumiu): deixa de apontar para ele; {@code a.meetUrl} só sai quando o link era o dele. */
	@Modifying
	@Query("update Appointment a set a.googleEventId = null, a.meetUrl = null where a.id = :id")
	int clearMeet(@Param("id") UUID id);

	@Modifying
	@Query("update Appointment a set a.googleEventId = null where a.id = :id")
	int clearEventKeepingLink(@Param("id") UUID id);

	/** Sessões online confirmadas, futuras, sem link: o que falta preencher ao conectar a conta. */
	@Query("select a.id from Appointment a where a.status = :status and a.modality = :modality and a.meetUrl is null "
			+ "and a.googleEventId is null and a.scheduledAt >= :from order by a.scheduledAt asc")
	List<UUID> idsMissingMeet(@Param("status") AppointmentStatus status, @Param("modality") AppointmentModality modality,
			@Param("from") Instant from, Pageable page);

	/** Sessões futuras do paciente que têm evento no Google, antes de serem canceladas. */
	@Query("select a.id from Appointment a where a.contact.id = :contactId and a.googleEventId is not null "
			+ "and a.status in :active and a.scheduledAt > :now")
	List<UUID> idsWithEventOfContact(@Param("contactId") UUID contactId, @Param("now") Instant now,
			@Param("active") Collection<AppointmentStatus> active);

	@Query("select a.id from Appointment a where a.seriesId = :seriesId and a.googleEventId is not null "
			+ "and a.status = :status and a.scheduledAt > :now")
	List<UUID> idsWithEventOfSeries(@Param("seriesId") UUID seriesId, @Param("now") Instant now,
			@Param("status") AppointmentStatus status);

	@Transactional
	@Modifying
	@Query("update Appointment a set a.status = :expired, a.updatedAt = :now where a.status = :pending "
			+ "and (a.createdAt < :cutoff or a.scheduledAt <= :now)")
	int expirePending(@Param("now") Instant now, @Param("cutoff") Instant cutoff,
			@Param("pending") AppointmentStatus pending, @Param("expired") AppointmentStatus expired);

	default int expirePending(Instant now, Duration ttl) {
		return expirePending(now, now.minus(ttl), AppointmentStatus.PENDING, AppointmentStatus.EXPIRED);
	}
}
