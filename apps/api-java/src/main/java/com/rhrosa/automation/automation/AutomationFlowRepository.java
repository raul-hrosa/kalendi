package com.rhrosa.automation.automation;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AutomationFlowRepository extends JpaRepository<AutomationFlow, UUID> {

	Optional<AutomationFlow> findFirstByKeyAndActiveTrue(String key);
}
