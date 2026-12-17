package com.rhrosa.automation.partners;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PartnerApplicationRepository extends JpaRepository<PartnerApplication, UUID> {

	boolean existsByEmailIgnoreCase(String email);

	List<PartnerApplication> findTop300ByOrderByCreatedAtDesc();

	List<PartnerApplication> findTop300ByStatusOrderByCreatedAtDesc(PartnerStatus status);

	@Query("select p.status, count(p) from PartnerApplication p group by p.status")
	List<Object[]> countByStatus();
}
