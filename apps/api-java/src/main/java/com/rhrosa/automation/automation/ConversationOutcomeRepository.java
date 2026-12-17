package com.rhrosa.automation.automation;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationOutcomeRepository extends JpaRepository<ConversationOutcome, UUID> {

	/** Resultados do período: conversas distintas, no total e por tipo. */
	interface TypeCount {
		String getType();

		long getTotal();
	}

	interface RefCount {
		UUID getRefId();

		long getTotal();
	}

	@Query("select count(distinct o.conversationId) from ConversationOutcome o "
			+ "where o.createdAt >= :from and o.createdAt < :to")
	long countConversations(@Param("from") Instant from, @Param("to") Instant to);

	@Query("select o.type as type, count(distinct o.conversationId) as total from ConversationOutcome o "
			+ "where o.createdAt >= :from and o.createdAt < :to group by o.type order by count(distinct o.conversationId) desc")
	List<TypeCount> countByType(@Param("from") Instant from, @Param("to") Instant to);

	long countByTypeAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(String type, Instant from, Instant to);

	/** As perguntas mais respondidas do período (a quantidade é de resultados, não de conversas). */
	@Query("select o.refId as refId, count(o) as total from ConversationOutcome o where o.type = :type "
			+ "and o.refId is not null and o.createdAt >= :from and o.createdAt < :to group by o.refId "
			+ "order by count(o) desc")
	List<RefCount> topRefs(@Param("type") String type, @Param("from") Instant from, @Param("to") Instant to,
			Pageable page);

	@Modifying
	@Query("delete from ConversationOutcome o where o.conversationId in :ids")
	int deleteByConversations(@Param("ids") Collection<UUID> conversationIds);
}
