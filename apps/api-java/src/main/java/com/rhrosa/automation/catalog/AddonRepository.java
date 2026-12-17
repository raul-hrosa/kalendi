package com.rhrosa.automation.catalog;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AddonRepository extends JpaRepository<Addon, String> {

	List<Addon> findAllByOrderBySortOrderAscKeyAsc();
}
