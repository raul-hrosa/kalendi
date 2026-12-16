package com.rhrosa.automation.archfixtures;

import org.springframework.data.jpa.repository.Query;

/** Fixture: viola "sem @Query nativa". Não é repositório Spring Data (não estende Repository). */
public interface BadNativeRepository {

	@Query(value = "select 1", nativeQuery = true)
	int one();
}
