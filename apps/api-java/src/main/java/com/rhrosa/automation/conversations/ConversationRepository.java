package com.rhrosa.automation.conversations;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

	/** Quantas conversas cada contato tem, numa consulta só (a lista de contatos não faz N+1). */
	interface CountByContact {
		UUID getContactId();

		long getTotal();
	}

	@Query("select c.contactId as contactId, count(c) as total from Conversation c where c.contactId in :ids "
			+ "group by c.contactId")
	List<CountByContact> countByContact(@Param("ids") Collection<UUID> ids);

	List<Conversation> findTop20ByContactIdOrderByLastMessageAtDesc(UUID contactId);
}
