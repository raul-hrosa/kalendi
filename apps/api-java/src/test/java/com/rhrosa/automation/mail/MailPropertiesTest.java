package com.rhrosa.automation.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MailPropertiesTest {

	@Test
	void aBlankCopyAddressMeansNoCopy() {
		assertThat(new MailProperties("", "Agenda <a@x.com>", "").bcc()).isNull();
		assertThat(new MailProperties("", "Agenda <a@x.com>", "   ").bcc()).isNull();
		assertThat(new MailProperties("", "Agenda <a@x.com>", null).bcc()).isNull();
	}

	@Test
	void aValidCopyAddressIsKeptWithoutSurroundingSpaces() {
		assertThat(new MailProperties("", "Agenda <a@x.com>", " dono@visaopsi.com.br ").bcc()).isEqualTo("dono@visaopsi.com.br");
	}

	@Test
	void anInvalidCopyAddressStopsTheStartupWithAClearMessage() {
		assertThatThrownBy(() -> new MailProperties("", "Agenda <a@x.com>", "isso-nao-e-email"))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("MAIL_BCC");
		assertThatThrownBy(() -> new MailProperties("", "Agenda <a@x.com>", "a@x.com, b@x.com"))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("MAIL_BCC");
	}
}
