package com.rhrosa.automation.automation;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AutomationEventRepository extends JpaRepository<AutomationEvent, UUID> {

	/** Uma etapa alcançada por uma execução iniciada no período (sem repetição). */
	List<AutomationEvent> findByExecutionIdInOrderByCreatedAtAsc(Collection<UUID> executionIds);

	interface Reached {
		String getStep();

		UUID getExecutionId();
	}

	/** Quando uma execução iniciada no período chegou a uma etapa, e quando ela começou. */
	interface Arrival {
		Instant getArrivedAt();

		Instant getStartedAt();
	}

	@Query("select distinct e.toStep as step, e.executionId as executionId from AutomationEvent e "
			+ "join AutomationExecution x on x.id = e.executionId where e.toStep like :prefix "
			+ "and x.startedAt >= :from and x.startedAt < :to")
	List<Reached> reachedSteps(@Param("prefix") String prefix, @Param("from") Instant from, @Param("to") Instant to);

	@Query("select e.createdAt as arrivedAt, x.startedAt as startedAt from AutomationEvent e "
			+ "join AutomationExecution x on x.id = e.executionId where e.toStep = :step "
			+ "and x.startedAt >= :from and x.startedAt < :to")
	List<Arrival> arrivals(@Param("step") String step, @Param("from") Instant from, @Param("to") Instant to);

	@Modifying
	@Query("delete from AutomationEvent e where e.conversationId in :ids")
	int deleteByConversations(@Param("ids") Collection<UUID> conversationIds);
}
