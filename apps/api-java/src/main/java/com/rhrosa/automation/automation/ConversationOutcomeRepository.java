package com.rhrosa.automation.automation;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationOutcomeRepository extends JpaRepository<ConversationOutcome, UUID> {
}
