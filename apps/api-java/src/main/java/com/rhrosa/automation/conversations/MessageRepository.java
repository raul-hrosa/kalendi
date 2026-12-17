package com.rhrosa.automation.conversations;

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

	/** O cursor do simulador: a mensagem só vale se for de uma conversa do próprio contato naquele canal. */
	@Query("select m from Message m where m.id = :id and m.conversation.contact.id = :contactId "
			+ "and m.conversation.channelAccount.id = :channelId")
	Optional<Message> findCursor(@Param("id") UUID id, @Param("contactId") UUID contactId,
			@Param("channelId") UUID channelId);

	/**
	 * O que o visitante do simulador ainda não viu, em qualquer conversa dele no canal (a anotação do sistema fica
	 * só no painel). Com {@code lookback}, também reenvia o que chegou a partir de {@code since}: o cliente
	 * deduplica pelo id, e uma mensagem gravada fora de ordem não se perde.
	 */
	@Query("select m from Message m where m.conversation.contact.id = :contactId "
			+ "and m.conversation.channelAccount.id = :channelId and m.senderType <> :system and m.id <> :after "
			+ "and (m.seq > :seq or (:lookback = true and m.createdAt >= :since)) order by m.seq asc")
	List<Message> findVisibleAfter(@Param("contactId") UUID contactId, @Param("channelId") UUID channelId,
			@Param("system") SenderType system, @Param("after") UUID after, @Param("seq") long seq,
			@Param("lookback") boolean lookback, @Param("since") Instant since, Pageable page);

	/** As últimas mensagens da conversa que o visitante vê, da mais nova para a mais antiga. */
	@Query("select m from Message m where m.conversation.id = :conversationId and m.senderType <> :system "
			+ "order by m.seq desc")
	List<Message> findVisibleLatest(@Param("conversationId") UUID conversationId,
			@Param("system") SenderType system, Pageable page);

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
