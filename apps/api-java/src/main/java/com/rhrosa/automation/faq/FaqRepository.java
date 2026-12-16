package com.rhrosa.automation.faq;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface FaqRepository extends JpaRepository<FaqEntry, UUID> {

	List<FaqEntry> findAllByOrderBySortOrderAscTitleAsc();

	@Query("select max(f.sortOrder) from FaqEntry f")
	Integer maxSortOrder();
}
