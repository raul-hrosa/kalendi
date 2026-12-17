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
@SpringBootTest(properties = { PostgresIT.JWT_SECRET, PostgresIT.SIMULATOR_SECRET })
@Import({ TestcontainersConfiguration.class, RecordingMailer.Config.class })
public abstract class PostgresIT {

	public static final String JWT_SECRET = "app.jwt-secret=test-jwt-secret-0123456789abcdef-aaaa";
	public static final String SIMULATOR_SECRET = "app.simulator-jwt-secret=test-simulator-secret-0123456789-bbb";
}
