package com.rhrosa.automation.billing;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

	/** Trava a linha: dois eventos iguais ao mesmo tempo viram fila e dão o mesmo resultado. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Subscription> findByGatewaySubscriptionId(String gatewaySubscriptionId);
}
