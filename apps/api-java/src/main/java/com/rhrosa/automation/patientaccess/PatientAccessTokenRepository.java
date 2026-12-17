package com.rhrosa.automation.patientaccess;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PatientAccessTokenRepository extends JpaRepository<PatientAccessToken, UUID> {

	/** Apaga os links do e-mail, sem diferenciar maiúsculas (o paciente pode ter digitado de outro jeito). */
	@Modifying
	@Query("delete from PatientAccessToken t where lower(t.email) = lower(:email)")
	int deleteByEmail(@Param("email") String email);
}
