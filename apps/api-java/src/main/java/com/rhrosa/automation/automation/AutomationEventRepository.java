package com.rhrosa.automation.automation;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AutomationEventRepository extends JpaRepository<AutomationEvent, UUID> {
}
