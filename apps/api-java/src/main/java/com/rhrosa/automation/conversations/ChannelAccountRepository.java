package com.rhrosa.automation.conversations;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChannelAccountRepository extends JpaRepository<ChannelAccount, UUID> {

	List<ChannelAccount> findByTenantIdOrderByCreatedAtAsc(UUID tenantId);

	Optional<ChannelAccount> findByIdAndTenantId(UUID id, UUID tenantId);

	/** A empresa dona do endereço do simulador, ativo ou não (o endereço é único). */
	@Query("select c.tenantId from ChannelAccount c where c.channelType = :type and c.externalId = :externalId")
	Optional<UUID> ownerOf(@Param("type") ChannelType type, @Param("externalId") String externalId);

	/** Troca o endereço do simulador quando a empresa muda de slug. */
	@org.springframework.data.jpa.repository.Modifying
	@Query("update ChannelAccount c set c.externalId = :to where c.tenantId = :tenantId and c.channelType = :type "
			+ "and c.externalId = :from")
	int moveAddress(@Param("tenantId") UUID tenantId, @Param("type") ChannelType type, @Param("from") String from,
			@Param("to") String to);

	/** O canal do simulador da empresa: o endereço dela (slug) é o {@code external_id}. */
	@Query("select c from ChannelAccount c where c.channelType = :type and c.externalId = :externalId "
			+ "and c.active = true")
	Optional<ChannelAccount> findActive(@Param("type") ChannelType type, @Param("externalId") String externalId);
}
