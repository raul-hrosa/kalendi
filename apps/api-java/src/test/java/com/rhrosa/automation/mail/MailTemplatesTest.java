package com.rhrosa.automation.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class MailTemplatesTest {

	private static final String LINK = "https://app.visaopsi.com.br/verificar-email?token=abc_DEF-1&x=2";

	@Test
	void everyTemplateHasAnHtmlPartWithTheBrandAndAPlainTextPart() {
		List<MailMessage> all = List.of(MailTemplates.emailVerification("a@b.co", "Ana", LINK),
				MailTemplates.welcome("a@b.co", "Ana", "https://app/painel"),
				MailTemplates.passwordReset("a@b.co", LINK), MailTemplates.requestReceived("a@b.co", "hoje"),
				MailTemplates.newRequest("a@b.co", "hoje", "https://app/painel/pedidos"),
				MailTemplates.patientAccess("a@b.co", LINK),
				MailTemplates.sessionRescheduled("a@b.co", "hoje", true, "https://meet/x"),
				MailTemplates.sessionCancelled("a@b.co", "hoje"),
				MailTemplates.requestApproved("a@b.co", "hoje", false, null),
				MailTemplates.requestDeclined("a@b.co", "hoje"));

		for (MailMessage m : all) {
			assertThat(m.html()).as(m.subject()).startsWith("<!DOCTYPE html>").contains("lang=\"pt-BR\"")
					.contains("charset=\"utf-8\"").contains("Visão Psi");
			assertThat(m.text()).as(m.subject()).isNotBlank().doesNotContain("<");
		}
	}

	@Test
	void theButtonLinksToTheUrlAndTheAmpersandIsEscapedInTheHtmlOnly() {
		MailMessage m = MailTemplates.emailVerification("a@b.co", "Ana", LINK);

		assertThat(m.html()).contains("href=\"https://app.visaopsi.com.br/verificar-email?token=abc_DEF-1&amp;x=2\"")
				.contains("Confirmar e-mail");
		assertThat(m.text()).contains(LINK);
	}

	@Test
	void dataFromUsersIsEscapedSoItCannotInjectMarkup() {
		MailMessage m = MailTemplates.emailVerification("a@b.co", "<script>alert(1)</script>", LINK);

		assertThat(m.html()).doesNotContain("<script>").contains("&lt;script&gt;");
	}

	@Test
	void aSessionLinkThatIsNotHttpIsNotRenderedAsAClickableButton() {
		MailMessage m = MailTemplates.requestApproved("a@b.co", "hoje", true, "javascript:alert(1)");

		assertThat(m.html()).doesNotContain("href=\"javascript:");
	}

	@Test
	void theHiddenCopyIsKeptWhenAddedToATemplate() {
		MailMessage m = MailTemplates.welcome("a@b.co", "Ana", "https://app/painel").withBcc("dono@exemplo.com");

		assertThat(m.bcc()).isEqualTo("dono@exemplo.com");
		assertThat(m.html()).isNotBlank();
	}
}
