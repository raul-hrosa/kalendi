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

public interface AutomationExecutionRepository extends JpaRepository<AutomationExecution, UUID> {

	/** As execuções mais recentes, de uma conversa ou de todas. O filtro vem com um indicador (parâmetro nulo não tem tipo). */
	@Query("select x from AutomationExecution x where (:byConversation = false or x.conversationId = :conversationId) "
			+ "order by x.startedAt desc, x.id desc")
	List<AutomationExecution> findRecent(@Param("byConversation") boolean byConversation,
			@Param("conversationId") UUID conversationId, Pageable page);

	interface StepCount {
		String getStep();

		long getTotal();
	}

	/** Execuções iniciadas no período e paradas (expiradas ou canceladas), pela última etapa alcançada. */
	@Query("select x.currentStep as step, count(x) as total from AutomationExecution x "
			+ "where x.startedAt >= :from and x.startedAt < :to and x.status in :statuses and x.currentStep like :prefix "
			+ "group by x.currentStep")
	List<StepCount> abandonedBySteps(@Param("statuses") Collection<ExecutionStatus> statuses,
			@Param("prefix") String prefix, @Param("from") Instant from, @Param("to") Instant to);

	@Modifying
	@Query("delete from AutomationExecution e where e.conversationId in :ids")
	int deleteByConversations(@Param("ids") Collection<UUID> conversationIds);

	List<AutomationExecution> findByConversationIdAndStatus(UUID conversationId, ExecutionStatus status);

	/** As execuções das conversas, a mais recente primeiro (a lista de conversas mostra a última de cada uma). */
	@Query("select e from AutomationExecution e where e.conversationId in :ids order by e.startedAt desc, e.id desc")
	List<AutomationExecution> findOfConversations(@Param("ids") Collection<UUID> conversationIds);
}
