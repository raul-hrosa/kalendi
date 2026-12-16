package com.rhrosa.automation;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;

/** Regras de arquitetura (spec, segurança): valem para o código de produção e provam que pegam violações. */
class ArchitectureTest {

	private static final String BASE = "com.rhrosa.automation";

	private final JavaClasses production = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
			.importPackages(BASE);

	private final JavaClasses fixtures = new ClassFileImporter().importPackages(BASE + ".archfixtures");

	/** A regra vale para o código de produção e acusa cada classe de exemplo que a viola. */
	private void enforced(ArchRule rule, String... violatingFixtures) {
		rule.check(production);
		var failure = assertThatThrownBy(() -> rule.check(fixtures)).isInstanceOf(AssertionError.class);
		for (String fixture : violatingFixtures) {
			failure.hasMessageContaining(fixture);
		}
	}

	@Test
	void onlyCommonMayUseLowLevelDataAccess() {
		enforced(ArchitectureRules.LOW_LEVEL_DATA_ACCESS_ONLY_IN_COMMON, "BadEntityManagerUser", "BadJdbcUser",
				"BadHibernateSessionUser");
	}

	@Test
	void nativeQueriesAreForbidden() {
		enforced(ArchitectureRules.NO_NATIVE_QUERIES, "BadNativeRepository", "BadNativeAnnotationRepository");
	}

	@Test
	void controllersDoNotAccessRepositories() {
		enforced(ArchitectureRules.CONTROLLERS_NOT_USING_REPOSITORIES, "BadController");
	}

	@Test
	void noFieldInjection() {
		enforced(ArchitectureRules.NO_FIELD_INJECTION, "BadController");
	}

	@Test
	void theEngineIsPureJava() {
		enforced(ArchitectureRules.ENGINE_IS_PURE, "BadEngineSpringUser");
	}
}
