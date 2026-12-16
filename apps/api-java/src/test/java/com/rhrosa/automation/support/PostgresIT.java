package com.rhrosa.automation.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base dos testes de integração: sobe a aplicação inteira contra um Postgres 16 descartável. */
@SpringBootTest(properties = {
		"app.jwt-secret=test-jwt-secret-0123456789abcdef-aaaa",
		"app.simulator-jwt-secret=test-simulator-secret-0123456789-bbb" })
@Testcontainers
public abstract class PostgresIT {

	@Container
	@ServiceConnection
	protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
}
