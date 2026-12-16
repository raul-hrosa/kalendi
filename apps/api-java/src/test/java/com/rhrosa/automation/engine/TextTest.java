package com.rhrosa.automation.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class TextTest {

	@Test
	void normalizeDropsAccentsCaseAndPunctuation() {
		assertThat(Text.normalize("  Olá, Horário!!  de   Funcionamento? ")).isEqualTo("ola horario de funcionamento");
	}

	@Test
	void keywordsMatchTheStartOfAWordOnly() {
		String text = Text.normalize("vocês abrem aos sábados? aceita apix?");
		assertThat(Text.containsKeyword(text, "abre")).isTrue();
		assertThat(Text.containsKeyword(text, "sabado")).isTrue();
		assertThat(Text.containsKeyword(text, "pix")).isFalse();
		assertThat(Text.containsKeyword(text, "ab")).isFalse();
	}

	@Test
	void fitCutsWithAnEllipsis() {
		assertThat(Text.fit("abcdef", 6)).isEqualTo("abcdef");
		assertThat(Text.fit("abcdefg", 6)).isEqualTo("abcde…");
		assertThat(Text.capitalize("sexta")).isEqualTo("Sexta");
	}

	@Test
	void formatsDaysInPortuguese() {
		LocalDate friday = LocalDate.parse("2026-12-11");
		assertThat(Zones.formatDayShort(friday)).isEqualTo("Sex, 11/12");
		assertThat(Zones.formatDayLong(friday)).isEqualTo("sexta-feira 11/12/2026");
	}
}
