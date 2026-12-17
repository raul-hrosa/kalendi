package com.rhrosa.automation.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import com.rhrosa.automation.TestcontainersConfiguration;

/**
 * Base dos testes de integração: sobe a aplicação inteira contra um Postgres 16 descartável.
 * O container é um bean (@ServiceConnection) preso ao contexto: o Spring reaproveita o contexto
 * entre classes de teste, então o container não pode morrer ao fim de cada classe.
 */
@AutoConfigureMockMvc
@SpringBootTest(properties = { PostgresIT.JWT_SECRET, "demo.tenant-slugs=helena-souza,demo-it",
		"billing.asaas-api-key=test-asaas-key", "billing.webhook-token=test-asaas-webhook-token",
		PostgresIT.MAIL_BCC_PROP })
@Import({ TestcontainersConfiguration.class, RecordingMailer.Config.class })
public abstract class PostgresIT {

	public static final String JWT_SECRET = "app.jwt-secret=test-jwt-secret-0123456789abcdef-aaaa";

	public static final String MAIL_BCC = "copia@visaopsi.test";
	static final String MAIL_BCC_PROP = "mail.bcc=" + MAIL_BCC;

	/** O Asaas simulado: um servidor local por JVM, o mesmo para todas as classes (o contexto é compartilhado). */
	@org.springframework.test.context.DynamicPropertySource
	static void asaas(org.springframework.test.context.DynamicPropertyRegistry registry) {
		registry.add("billing.asaas-base-url", AsaasStub::url);
	}
}
