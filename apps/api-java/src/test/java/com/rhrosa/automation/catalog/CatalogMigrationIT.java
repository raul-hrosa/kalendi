package com.rhrosa.automation.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.rhrosa.automation.support.PostgresIT;

/** O catálogo nasce com os dois planos de hoje e a assinatura só aponta para plano que existe. */
class CatalogMigrationIT extends PostgresIT {

	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	PlanRepository plans;

	@Test
	void theBasicPlanIsActiveAtItsCurrentPrice() {
		Plan basic = plans.findById("BASIC").orElseThrow();
		assertThat(basic.getName()).isEqualTo("Básico");
		assertThat(basic.getMonthlyPriceCents()).isEqualTo(1990);
		assertThat(basic.isActive()).isTrue();
	}

	@Test
	void theCompletePlanIsInactiveWithThreeHundredWhatsAppMessages() {
		Plan complete = plans.findById("COMPLETE").orElseThrow();
		assertThat(complete.getMonthlyPriceCents()).isEqualTo(4990);
		assertThat(complete.isActive()).isFalse();
		assertThat(complete.getFeatures()).extracting(FeatureGrant::getFeatureKey, FeatureGrant::getQuota)
				.containsExactly(org.assertj.core.groups.Tuple.tuple("WHATSAPP_MESSAGES", 300));
	}

	@Test
	void theFeatureRegistryKnowsQuotaAndFlagFeatures() {
		assertThat(Feature.WHATSAPP_MESSAGES.kind()).isEqualTo(Feature.Kind.QUOTA);
		assertThat(Feature.VIDEO_ROOM.kind()).isEqualTo(Feature.Kind.FLAG);
	}

	@Test
	void aSubscriptionCannotPointToAPlanThatDoesNotExist() {
		UUID tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, name, slug, business_type, status, timezone, updated_at) "
				+ "VALUES (?, 'T', ?, 'PSYCHOLOGIST', 'ACTIVE', 'America/Sao_Paulo', now())", tenant,
				"t-" + tenant.toString().substring(0, 8));
		assertThatThrownBy(() -> jdbc.update("INSERT INTO subscriptions (tenant_id, plan_key, trial_ends_at, updated_at) "
				+ "VALUES (?, 'NAO_EXISTE', now(), now())", tenant)).isInstanceOf(DataIntegrityViolationException.class);
		jdbc.update("INSERT INTO subscriptions (tenant_id, plan_key, trial_ends_at, updated_at) "
				+ "VALUES (?, 'BASIC', now(), now())", tenant);
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT plan_key FROM subscriptions WHERE tenant_id = ?", tenant);
		assertThat(rows).hasSize(1);
	}
}
