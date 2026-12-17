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
@SpringBootTest(properties = { PostgresIT.JWT_SECRET, PostgresIT.SIMULATOR_SECRET, PostgresIT.WHATSAPP_APP_SECRET_PROP,
		PostgresIT.WHATSAPP_VERIFY_TOKEN_PROP, PostgresIT.WHATSAPP_ACCESS_TOKEN_PROP, PostgresIT.CHANNEL_SECRETS_KEY_PROP,
		"demo.tenant-slugs=clinica-saude,studio-bella,demo-it",
		"billing.asaas-api-key=test-asaas-key", "billing.webhook-token=test-asaas-webhook-token",
		"google.client-id=test-google-client", "google.client-secret=test-google-secret",
		"google.redirect-uri=http://localhost:3002/api/v1/integrations/google/callback" })
@Import({ TestcontainersConfiguration.class, RecordingMailer.Config.class })
public abstract class PostgresIT {

	public static final String JWT_SECRET = "app.jwt-secret=test-jwt-secret-0123456789abcdef-aaaa";
	public static final String SIMULATOR_SECRET = "app.simulator-jwt-secret=test-simulator-secret-0123456789-bbb";

	public static final String WHATSAPP_APP_SECRET = "test-whatsapp-app-secret";
	public static final String WHATSAPP_VERIFY_TOKEN = "test-verify-token";
	public static final String WHATSAPP_ACCESS_TOKEN = "test-env-token";
	/** 32 bytes (0x01) em base64. */
	public static final String CHANNEL_SECRETS_KEY = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";
	static final String WHATSAPP_APP_SECRET_PROP = "whatsapp.app-secret=" + WHATSAPP_APP_SECRET;
	static final String WHATSAPP_VERIFY_TOKEN_PROP = "whatsapp.verify-token=" + WHATSAPP_VERIFY_TOKEN;
	static final String WHATSAPP_ACCESS_TOKEN_PROP = "whatsapp.access-token=" + WHATSAPP_ACCESS_TOKEN;
	static final String CHANNEL_SECRETS_KEY_PROP = "whatsapp.secrets-key=" + CHANNEL_SECRETS_KEY;

	/** A Graph API simulada: um servidor local por JVM, o mesmo para todas as classes (o contexto é compartilhado). */
	@org.springframework.test.context.DynamicPropertySource
	static void graphApi(org.springframework.test.context.DynamicPropertyRegistry registry) {
		registry.add("whatsapp.graph-url", GraphApiStub::url);
		registry.add("billing.asaas-base-url", AsaasStub::url);
		registry.add("google.auth-url", () -> GoogleApiStub.url() + "/auth");
		registry.add("google.token-url", () -> GoogleApiStub.url() + "/token");
		registry.add("google.revoke-url", () -> GoogleApiStub.url() + "/revoke");
		registry.add("google.events-url", () -> GoogleApiStub.url() + "/events");
	}
}
