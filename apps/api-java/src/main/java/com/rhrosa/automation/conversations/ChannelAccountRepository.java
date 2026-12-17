package com.rhrosa.automation.conversations;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChannelAccountRepository extends JpaRepository<ChannelAccount, UUID> {

	/** O canal do simulador da empresa: o endereço dela (slug) é o {@code external_id}. */
	@Query("select c from ChannelAccount c where c.channelType = :type and c.externalId = :externalId "
			+ "and c.active = true")
	Optional<ChannelAccount> findActive(@Param("type") ChannelType type, @Param("externalId") String externalId);
}
