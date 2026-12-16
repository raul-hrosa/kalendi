package com.rhrosa.automation;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import jakarta.persistence.EntityManager;

/** Regras de arquitetura do backend (segurança e isolamento por tenant). */
final class ArchitectureRules {

	private ArchitectureRules() {
	}

	/** Consultas só por repositórios: o filtro de tenant do Hibernate é a garantia de isolamento. */
	static final ArchRule ONLY_COMMON_USES_ENTITY_MANAGER = noClasses().that()
			.resideOutsideOfPackage("..common..").should().dependOnClassesThat()
			.areAssignableTo(EntityManager.class)
			.as("Só o pacote common pode usar EntityManager (consultas passam por repositórios)");

	/** SQL nativo ignora o @TenantId do Hibernate: proibido até haver uma consulta nativa revisada. */
	static final ArchRule NO_NATIVE_QUERIES = methods().that().areAnnotatedWith(Query.class)
			.should(new ArchCondition<JavaMethod>("não ser consulta nativa") {
				@Override
				public void check(JavaMethod method, ConditionEvents events) {
					if (method.getAnnotationOfType(Query.class).nativeQuery()) {
						events.add(SimpleConditionEvent.violated(method,
								method.getFullName() + " usa nativeQuery = true"));
					}
				}
			});

	static final ArchRule CONTROLLERS_NOT_USING_REPOSITORIES = noClasses().that().haveSimpleNameEndingWith("Controller")
			.should().dependOnClassesThat().areAssignableTo(Repository.class)
			.as("Controllers falam com services, nunca com repositórios");

	static final ArchRule NO_FIELD_INJECTION = noFields().should().beAnnotatedWith(Autowired.class)
			.as("Injeção por construtor, nunca por campo");
}
