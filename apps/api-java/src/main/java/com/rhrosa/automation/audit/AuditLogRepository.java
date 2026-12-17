package com.rhrosa.automation.audit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

	List<AuditLog> findByAction(String action);

	/**
	 * Uma página da trilha, mais recentes primeiro (console da plataforma). Cada filtro vem com um indicador em vez
	 * de parâmetro nulo, para o Postgres sempre saber o tipo. Paginação por chave, a partir do registro do cursor.
	 */
	@Query("select l, u, t from AuditLog l join User u on u.id = l.actorUserId left join Tenant t on t.id = l.tenantId "
			+ "where (:byTenant = false or l.tenantId = :tenantId) "
			+ "and (:byAction = false or l.action like :action escape '!') "
			+ "and (:byActorId = false or l.actorUserId = :actorId) "
			+ "and (:byActorText = false or lower(u.email) like :actorPattern escape '!' "
			+ "or lower(u.name) like :actorPattern escape '!') "
			+ "and (:byFrom = false or l.createdAt >= :from) and (:byTo = false or l.createdAt <= :to) "
			+ "and (:paging = false or l.createdAt < :cursorAt or (l.createdAt = :cursorAt and l.id < :cursorId)) "
			+ "order by l.createdAt desc, l.id desc")
	List<Object[]> findPage(@Param("byTenant") boolean byTenant, @Param("tenantId") UUID tenantId,
			@Param("byAction") boolean byAction, @Param("action") String action,
			@Param("byActorId") boolean byActorId, @Param("actorId") UUID actorId,
			@Param("byActorText") boolean byActorText, @Param("actorPattern") String actorPattern,
			@Param("byFrom") boolean byFrom, @Param("from") Instant from, @Param("byTo") boolean byTo,
			@Param("to") Instant to, @Param("paging") boolean paging, @Param("cursorAt") Instant cursorAt,
			@Param("cursorId") UUID cursorId, Pageable page);
}
