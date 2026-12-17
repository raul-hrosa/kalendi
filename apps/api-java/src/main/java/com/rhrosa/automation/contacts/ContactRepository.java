package com.rhrosa.automation.contacts;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContactRepository extends JpaRepository<Contact, UUID> {

	/** O paciente pode ter digitado o e-mail com outras maiúsculas do que está no cadastro. */
	boolean existsByEmailIgnoreCase(String email);

	@Query("select c from Contact c where c.phone = :phone")
	List<Contact> findByPhone(@Param("phone") String phone);

	/**
	 * Uma página da lista, mais recentes primeiro, com busca opcional por nome, telefone e e-mail. A paginação é por
	 * chave (a partir do contato do cursor), então a página 1000 custa o mesmo que a primeira.
	 */
	@Query("select c from Contact c where c.erasedAt is null "
			+ "and (:searching = false or lower(coalesce(c.name, '')) like :pattern escape '!' "
			+ "or c.phone like :phonePattern escape '!' or lower(coalesce(c.email, '')) like :pattern escape '!') "
			+ "and (:paging = false or c.createdAt < :cursorAt or (c.createdAt = :cursorAt and c.id < :cursorId)) "
			+ "order by c.createdAt desc, c.id desc")
	List<Contact> findPage(@Param("searching") boolean searching, @Param("pattern") String pattern,
			@Param("phonePattern") String phonePattern, @Param("paging") boolean paging,
			@Param("cursorAt") Instant cursorAt, @Param("cursorId") UUID cursorId, Pageable page);

	/** Paciente anonimizado (LGPD) não existe mais para o painel. */
	@Query("select c from Contact c where c.id = :id and c.erasedAt is null")
	Optional<Contact> findActiveById(@Param("id") UUID id);
}
