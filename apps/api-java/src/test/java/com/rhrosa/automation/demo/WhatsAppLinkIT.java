package com.rhrosa.automation.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.rhrosa.automation.channels.ChannelSecrets;
import com.rhrosa.automation.channels.whatsapp.WhatsAppProperties;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.PostgresIT;

/** Só desenvolvimento: liga o número de teste da Meta a uma empresa, como o antigo script whatsapp:link. */
class WhatsAppLinkIT extends PostgresIT {

	@Autowired
	WhatsAppLink link;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	private String slug() {
		return fx.session().tenant().getSlug();
	}

	private String phoneId() {
		return "pn-" + UUID.randomUUID().toString().substring(0, 8);
	}

	private String config(String phoneId) {
		return jdbc.queryForObject("SELECT config::text FROM channel_accounts WHERE channel_type = 'WHATSAPP_CLOUD' "
				+ "AND external_id = ?", String.class, phoneId);
	}

	@Test
	void linksTheNumberToTheCompanyAndSealsTheToken() {
		String slug = slug();
		String phone = phoneId();
		var result = link.link(slug, phone, "waba-123");

		assertThat(result.tokenSealed()).isTrue();
		String json = config(phone);
		assertThat(json).contains("\"phoneNumberId\"").contains(phone).contains("\"wabaId\"").contains("waba-123")
				.contains("accessTokenEnc");
		// o token nunca fica em claro no banco
		assertThat(json).doesNotContain(WHATSAPP_ACCESS_TOKEN);
		String sealed = jdbc.queryForObject("SELECT config->>'accessTokenEnc' FROM channel_accounts WHERE external_id = ?",
				String.class, phone);
		assertThat(ChannelSecrets.decrypt(sealed, CHANNEL_SECRETS_KEY)).isEqualTo(WHATSAPP_ACCESS_TOKEN);
	}

	@Test
	void runningAgainUpdatesTheSameAccountInsteadOfDuplicatingIt() {
		String slug = slug();
		String phone = phoneId();
		link.link(slug, phone, null);
		link.link(slug, phone, "waba-depois");

		assertThat(jdbc.queryForObject("SELECT count(*) FROM channel_accounts WHERE external_id = ?", Integer.class,
				phone)).isEqualTo(1);
		assertThat(config(phone)).contains("waba-depois");
	}

	@Test
	void anUnknownCompanyIsRefused() {
		assertThatThrownBy(() -> link.link("nao-existe-" + UUID.randomUUID(), phoneId(), null))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("não encontrada");
	}

	@Test
	void aNumberAlreadyLinkedToAnotherCompanyIsRefusedWithoutShowingItWhole() {
		String phone = phoneId();
		link.link(slug(), phone, null);
		String other = slug();

		assertThatThrownBy(() -> link.link(other, phone, null)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("já está ligado a outra empresa")
				.hasMessageNotContaining(phone);
	}

	@Test
	void productionIsRefused() {
		var production = new WhatsAppLink(null, new WhatsAppProperties(null, null, null, null, null, null),
				new com.rhrosa.automation.config.AppProperties("production", java.net.URI.create("http://localhost:3000"), 0,
						"a".repeat(32), "b".repeat(32), null, "postgresql://x"));
		assertThatThrownBy(() -> production.link("clinica-saude", "pn-1", null))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("só para desenvolvimento");
	}
}
