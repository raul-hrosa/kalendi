package com.rhrosa.automation.archfixtures;

import org.springframework.data.jpa.repository.NativeQuery;

/** Fixture: @NativeQuery (Spring Data 4) também ignora o @TenantId. Não é repositório Spring Data. */
public interface BadNativeAnnotationRepository {

	@NativeQuery("select 1")
	int one();
}
