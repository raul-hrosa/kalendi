package com.rhrosa.automation.services;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ServiceRepository extends JpaRepository<ServiceOffering, UUID> {

	/** Todos os serviços, ativos e inativos, na ordem em que o bot os oferece. */
	List<ServiceOffering> findAllByOrderBySortOrderAscNameAsc();

	/** Só os ativos: o que o bot oferece. */
	List<ServiceOffering> findAllByActiveTrueOrderBySortOrderAscNameAsc();

	List<ServiceOffering> findAllByActiveTrueOrderByNameAsc();

	@Query("select max(s.sortOrder) from ServiceOffering s")
	Integer maxSortOrder();
}
