package com.rhrosa.automation.series;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppointmentSeriesRepository extends JpaRepository<AppointmentSeries, UUID> {

	/** Séries ainda ativas dos contatos, a mais recente primeiro. */
	@Query("select s from AppointmentSeries s where s.contactId in :ids and s.endedAt is null "
			+ "order by s.createdAt desc")
	List<AppointmentSeries> findActiveByContacts(@Param("ids") Collection<UUID> ids);

	List<AppointmentSeries> findByContactIdOrderByCreatedAtAsc(UUID contactId);
}
