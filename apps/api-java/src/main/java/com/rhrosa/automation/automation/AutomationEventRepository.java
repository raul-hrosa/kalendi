package com.rhrosa.automation.automation;

import java.util.Collection;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AutomationEventRepository extends JpaRepository<AutomationEvent, UUID> {

	@Modifying
	@Query("delete from AutomationEvent e where e.conversationId in :ids")
	int deleteByConversations(@Param("ids") Collection<UUID> conversationIds);
}
