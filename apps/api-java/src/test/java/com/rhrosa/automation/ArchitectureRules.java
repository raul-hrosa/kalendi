package com.rhrosa.automation;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;

import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

/** Regras de arquitetura do backend (segurança e isolamento por tenant). */
final class ArchitectureRules {

	private ArchitectureRules() {
	}

	/**
	 * Todo acesso a dados passa por repositórios Spring Data: só eles herdam o filtro @TenantId. JdbcTemplate,
	 * sessões do Hibernate e EntityManager ignoram o isolamento por empresa. A sonda do health (SELECT 1,
	 * sem dados de empresa) e o provisionamento de empresa nova (TenantProvisioner: a empresa ainda não existe) e as somas entre empresas do console da plataforma (PlatformQueries: o @TenantId filtra por uma empresa só) e o upsert atômico do consumo do WhatsApp (UsageMeter: não existe em JPQL) e o gerador da demonstração (pacote demo: grava com datas passadas, sempre com o tenant_id explícito) são as únicas exceções fora de common.
	 */
	static final ArchRule LOW_LEVEL_DATA_ACCESS_ONLY_IN_COMMON = noClasses().that()
			.resideOutsideOfPackage("..common..").and().doNotHaveSimpleName("JdbcDatabaseProbe").and()
			.doNotHaveSimpleName("TenantProvisioner").and().doNotHaveSimpleName("PlatformQueries").and().doNotHaveSimpleName("UsageMeter").and().resideOutsideOfPackage("..demo..").should()
			.dependOnClassesThat()
			.areAssignableTo(EntityManager.class).orShould().dependOnClassesThat()
			.areAssignableTo(EntityManagerFactory.class).orShould().dependOnClassesThat()
			.areAssignableTo(Session.class).orShould().dependOnClassesThat()
			.areAssignableTo(SessionFactory.class).orShould().dependOnClassesThat()
			.areAssignableTo(StatelessSession.class).orShould().dependOnClassesThat()
			.areAssignableTo(JdbcOperations.class).orShould().dependOnClassesThat()
			.areAssignableTo(NamedParameterJdbcOperations.class).orShould().dependOnClassesThat()
			.areAssignableTo(JdbcClient.class)
			.as("Só o pacote common pode usar EntityManager/Session/JdbcTemplate (consultas passam por repositórios)");

	/** SQL nativo ignora o @TenantId do Hibernate: proibido até haver uma consulta nativa revisada. */
	static final ArchRule NO_NATIVE_QUERIES = methods().that().areAnnotatedWith(Query.class)
			.or().areAnnotatedWith(NativeQuery.class)
			.should(new ArchCondition<JavaMethod>("não ser consulta nativa") {
				@Override
				public void check(JavaMethod method, ConditionEvents events) {
					boolean nativeAnnotation = method.isAnnotatedWith(NativeQuery.class);
					boolean nativeFlag = method.isAnnotatedWith(Query.class)
							&& method.getAnnotationOfType(Query.class).nativeQuery();
					if (nativeAnnotation || nativeFlag) {
						events.add(SimpleConditionEvent.violated(method, method.getFullName() + " é consulta nativa"));
					}
				}
			});

	static final ArchRule CONTROLLERS_NOT_USING_REPOSITORIES = noClasses().that().haveSimpleNameEndingWith("Controller")
			.should().dependOnClassesThat().areAssignableTo(Repository.class)
			.as("Controllers falam com services, nunca com repositórios");

	static final ArchRule NO_FIELD_INJECTION = noFields().should().beAnnotatedWith(Autowired.class)
			.as("Injeção por construtor, nunca por campo");

	/**
	 * O motor de automação é Java puro (spec 5.1): sem Spring, sem JPA, sem acesso a dados e sem os pacotes de
	 * negócio. Tudo o que ele precisa vem pelas portas ({@code Ports}), o que o torna testável sem banco.
	 */
	static final ArchRule ENGINE_IS_PURE = noClasses().that().resideInAPackage("..engine..").should()
			.dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..",
					"org.hibernate..", "jakarta.servlet..", "..auth..", "..tenant..", "..contacts..")
			.as("O motor (engine) é Java puro: sem Spring, JPA ou servlet");
}
