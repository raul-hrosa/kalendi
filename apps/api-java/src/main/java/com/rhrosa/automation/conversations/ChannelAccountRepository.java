package com.rhrosa.automation.conversations;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ChannelAccountRepository extends JpaRepository<ChannelAccount, UUID> {
}
