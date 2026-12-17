package com.rhrosa.automation.conversations;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

	/** Quantas conversas cada contato tem, numa consulta só (a lista de contatos não faz N+1). */
	interface CountByContact {
		UUID getContactId();

		long getTotal();
	}

	@Query("select c.contact.id as contactId, count(c) as total from Conversation c where c.contact.id in :ids "
			+ "group by c.contact.id")
	List<CountByContact> countByContact(@Param("ids") Collection<UUID> ids);

	List<Conversation> findTop20ByContactIdOrderByLastMessageAtDesc(UUID contactId);

	/** Trava a linha da conversa: uma ação por vez (mensagem do contato, atendente, encerramento). */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from Conversation c where c.id = :id")
	Optional<Conversation> lockById(@Param("id") UUID id);

	/** A conversa mais recente do contato no canal, aberta ou não. */
	@Query("select c from Conversation c where c.contact.id = :contactId and c.channelAccount.id = :channelId "
			+ "order by c.createdAt desc")
	List<Conversation> findLatestOf(@Param("contactId") UUID contactId, @Param("channelId") UUID channelId,
			Pageable page);

	@Query("select c from Conversation c where c.contact.id = :contactId and c.channelAccount.id = :channelId "
			+ "and c.status = :open")
	Optional<Conversation> findOpen(@Param("contactId") UUID contactId, @Param("channelId") UUID channelId,
			@Param("open") ConversationStatus open);

	/**
	 * Uma página da lista, mais recentes primeiro. Os filtros de status e modo vêm com um indicador (em vez de
	 * parâmetro nulo) para o Postgres sempre saber o tipo. Paginação por chave.
	 */
	@Query("select c from Conversation c join fetch c.contact join fetch c.channelAccount left join fetch c.assignedUser "
			+ "where (:byStatus = false or c.status = :status) and (:byMode = false or c.mode = :mode) "
			+ "and (:paging = false or c.lastMessageAt < :cursorAt or (c.lastMessageAt = :cursorAt and c.id < :cursorId)) "
			+ "order by c.lastMessageAt desc, c.id desc")
	List<Conversation> findPage(@Param("byStatus") boolean byStatus, @Param("status") ConversationStatus status,
			@Param("byMode") boolean byMode, @Param("mode") ConversationMode mode, @Param("paging") boolean paging,
			@Param("cursorAt") Instant cursorAt, @Param("cursorId") UUID cursorId, Pageable page);

	@Query("select c from Conversation c join fetch c.contact join fetch c.channelAccount left join fetch c.assignedUser "
			+ "where c.id = :id")
	Optional<Conversation> findDetail(@Param("id") UUID id);

	long countByStatus(ConversationStatus status);

	@Query("select count(c) from Conversation c where c.createdAt >= :from and c.createdAt < :to")
	long countCreated(@Param("from") Instant from, @Param("to") Instant to);

	/** Encerradas no período; com {@code onlyAutomated}, só as que nunca passaram por um atendente. */
	@Query("select count(c) from Conversation c where c.status = :closed and c.closedAt >= :from and c.closedAt < :to "
			+ "and (:onlyAutomated = false or c.handedOffAt is null)")
	long countClosed(@Param("closed") ConversationStatus closed, @Param("from") Instant from,
			@Param("to") Instant to, @Param("onlyAutomated") boolean onlyAutomated);

	/** Momento de criação das conversas do período (para agrupar por dia local, no fuso da empresa). */
	@Query("select c.createdAt from Conversation c where c.createdAt >= :from and c.createdAt < :to")
	List<Instant> createdBetween(@Param("from") Instant from, @Param("to") Instant to);

	/** As conversas mais recentes, com contato, canal e responsável já carregados. */
	@Query("select c from Conversation c join fetch c.contact join fetch c.channelAccount "
			+ "left join fetch c.assignedUser order by c.lastMessageAt desc, c.id desc")
	List<Conversation> findRecent(Pageable page);

	long countByStatusAndMode(ConversationStatus status, ConversationMode mode);

	@Modifying
	@Query("delete from Conversation c where c.contact.id = :contactId")
	int deleteByContact(@Param("contactId") UUID contactId);

	/** Ids das conversas de um contato (para apagar o paciente). */
	@Query("select c.id from Conversation c where c.contact.id = :contactId")
	List<UUID> idsByContact(@Param("contactId") UUID contactId);
}
