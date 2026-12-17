package com.rhrosa.automation.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class DotenvTest {

	@Test
	void parsesPlainQuotedAndExportedLines() {
		Map<String, String> v = Dotenv.parse("""
				# comentário
				PLAIN=abc
				QUOTED="Agenda Psi <a@b.co>"
				SINGLE='x y'
				export EXPORTED=1

				EMPTY=
				URL=postgresql://u:p@h:5432/db?a=1&b=2
				HASH=senha#com#cerquilha
				   SPACED   =  valor  \s
				""");

		assertThat(v).containsEntry("PLAIN", "abc").containsEntry("QUOTED", "Agenda Psi <a@b.co>")
				.containsEntry("SINGLE", "x y").containsEntry("EXPORTED", "1").containsEntry("EMPTY", "")
				.containsEntry("URL", "postgresql://u:p@h:5432/db?a=1&b=2")
				.containsEntry("HASH", "senha#com#cerquilha").containsEntry("SPACED", "valor");
		assertThat(v).doesNotContainKey("# comentário");
	}

	@Test
	void acceptsWindowsLineEndingsAndAByteOrderMark() {
		Map<String, String> v = Dotenv.parse("﻿A=1\r\nB=2\r\n");

		assertThat(v).containsEntry("A", "1").containsEntry("B", "2");
	}

	@Test
	void readsTheFileAsUtf8SoAccentsSurvive(@TempDir Path dir) throws Exception {
		Path file = dir.resolve(".env");
		Files.writeString(file, "MAIL_FROM=Visão Psi <nao-responda@visaopsi.com.br>\n", StandardCharsets.UTF_8);

		assertThat(Dotenv.read(file)).containsEntry("MAIL_FROM", "Visão Psi <nao-responda@visaopsi.com.br>");
	}

	@Test
	void aMissingFileIsEmpty(@TempDir Path dir) {
		assertThat(Dotenv.read(dir.resolve("nao-existe"))).isEmpty();
	}

	@Test
	void thePostProcessorExposesTheValuesButTheRealEnvironmentWins(@TempDir Path dir) throws Exception {
		Path file = dir.resolve(".env");
		Files.writeString(file, "MAIL_FROM=Visão Psi <a@b.co>\nJWT_SECRET=do-arquivo\n", StandardCharsets.UTF_8);
		StandardEnvironment env = new StandardEnvironment();
		env.getPropertySources().addFirst(new MapPropertySource("os", Map.of("JWT_SECRET", "do-ambiente")));

		new DotenvEnvironmentPostProcessor(file).postProcessEnvironment(env, null);

		assertThat(env.getProperty("MAIL_FROM")).isEqualTo("Visão Psi <a@b.co>");
		assertThat(env.getProperty("JWT_SECRET")).isEqualTo("do-ambiente");
	}
}
