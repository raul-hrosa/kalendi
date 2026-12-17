package com.rhrosa.automation.automation;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AutomationExecutionRepository extends JpaRepository<AutomationExecution, UUID> {

	@Modifying
	@Query("delete from AutomationExecution e where e.conversationId in :ids")
	int deleteByConversations(@Param("ids") Collection<UUID> conversationIds);

	List<AutomationExecution> findByConversationIdAndStatus(UUID conversationId, ExecutionStatus status);

	/** As execuções das conversas, a mais recente primeiro (a lista de conversas mostra a última de cada uma). */
	@Query("select e from AutomationExecution e where e.conversationId in :ids order by e.startedAt desc, e.id desc")
	List<AutomationExecution> findOfConversations(@Param("ids") Collection<UUID> conversationIds);
}
