package com.rhrosa.automation;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/** Regras de arquitetura (spec, segurança): valem para o código de produção e provam que pegam violações. */
class ArchitectureTest {

	private static final String BASE = "com.rhrosa.automation";

	private final com.tngtech.archunit.core.domain.JavaClasses production = new ClassFileImporter()
			.withImportOption(new ImportOption.DoNotIncludeTests()).importPackages(BASE);

	private final com.tngtech.archunit.core.domain.JavaClasses fixtures = new ClassFileImporter()
			.importPackages(BASE + ".archfixtures");

	@Test
	void onlyCommonMayUseLowLevelDataAccess() {
		ArchitectureRules.LOW_LEVEL_DATA_ACCESS_ONLY_IN_COMMON.check(production);
		assertThatThrownBy(() -> ArchitectureRules.LOW_LEVEL_DATA_ACCESS_ONLY_IN_COMMON.check(fixtures))
				.isInstanceOf(AssertionError.class).hasMessageContaining("BadEntityManagerUser")
				.hasMessageContaining("BadJdbcUser").hasMessageContaining("BadHibernateSessionUser");
	}

	@Test
	void nativeQueriesAreForbidden() {
		ArchitectureRules.NO_NATIVE_QUERIES.check(production);
		assertThatThrownBy(() -> ArchitectureRules.NO_NATIVE_QUERIES.check(fixtures))
				.isInstanceOf(AssertionError.class).hasMessageContaining("BadNativeRepository")
				.hasMessageContaining("BadNativeAnnotationRepository");
	}

	@Test
	void controllersDoNotAccessRepositories() {
		ArchitectureRules.CONTROLLERS_NOT_USING_REPOSITORIES.check(production);
		assertThatThrownBy(() -> ArchitectureRules.CONTROLLERS_NOT_USING_REPOSITORIES.check(fixtures))
				.isInstanceOf(AssertionError.class).hasMessageContaining("BadController");
	}

	@Test
	void noFieldInjection() {
		ArchitectureRules.NO_FIELD_INJECTION.check(production);
		assertThatThrownBy(() -> ArchitectureRules.NO_FIELD_INJECTION.check(fixtures))
				.isInstanceOf(AssertionError.class).hasMessageContaining("BadController");
	}
}
