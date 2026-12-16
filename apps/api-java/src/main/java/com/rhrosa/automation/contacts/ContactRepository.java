package com.rhrosa.automation.contacts;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContactRepository extends JpaRepository<Contact, UUID> {

	@Query("select c from Contact c where c.phone = :phone")
	List<Contact> findByPhone(@Param("phone") String phone);
}
