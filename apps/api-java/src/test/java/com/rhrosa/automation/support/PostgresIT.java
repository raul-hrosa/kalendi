package com.rhrosa.automation.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base dos testes de integração: sobe a aplicação inteira contra um Postgres 16 descartável. */
@SpringBootTest
@Testcontainers
public abstract class PostgresIT {

	@Container
	@ServiceConnection
	protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
}
