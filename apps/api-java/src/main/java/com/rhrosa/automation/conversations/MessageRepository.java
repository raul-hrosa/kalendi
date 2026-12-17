package com.rhrosa.automation.conversations;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, UUID> {

	String WITH_SENDER = "select m from Message m left join fetch m.senderUser ";

	/** As últimas mensagens da conversa, da mais nova para a mais antiga. */
	@Query(WITH_SENDER + "where m.conversation.id = :conversationId order by m.seq desc")
	List<Message> findLatest(@Param("conversationId") UUID conversationId, Pageable page);

	/** As mensagens depois de {@code seq}, em ordem crescente (polling). */
	@Query(WITH_SENDER + "where m.conversation.id = :conversationId and m.seq > :seq order by m.seq asc")
	List<Message> findAfter(@Param("conversationId") UUID conversationId, @Param("seq") long seq, Pageable page);

	@Query(WITH_SENDER + "where m.id = :id")
	Optional<Message> findViewById(@Param("id") UUID id);

	/** A seq de uma mensagem da conversa (o cursor do polling), se ela existir ali. */
	@Query("select m.seq from Message m where m.id = :id and m.conversation.id = :conversationId")
	Optional<Long> findSeq(@Param("id") UUID id, @Param("conversationId") UUID conversationId);

	boolean existsByConversationIdAndExternalId(UUID conversationId, String externalId);

	/** A última mensagem de cada conversa, numa consulta só. */
	@Query("select m from Message m where m.seq in (select max(x.seq) from Message x "
			+ "where x.conversation.id in :ids group by x.conversation.id)")
	List<Message> lastOf(@Param("ids") Collection<UUID> conversationIds);

	/** Carrega a mensagem com a conversa, o contato e o canal, para o envio. */
	@Query("select m from Message m join fetch m.conversation c join fetch c.contact join fetch c.channelAccount "
			+ "where m.id = :id")
	Optional<Message> findForDelivery(@Param("id") UUID id);

	@Modifying
	@Query("delete from Message m where m.conversation.id in :ids")
	int deleteByConversations(@Param("ids") Collection<UUID> conversationIds);
}
