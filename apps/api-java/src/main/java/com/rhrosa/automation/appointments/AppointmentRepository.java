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
			+ "sum(case when a.status = :completed and a.paid = false then coalesce(s.price, 0) else 0 end)) "
			+ "from Appointment a join a.service s where a.contact.id in :ids group by a.contact.id")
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
