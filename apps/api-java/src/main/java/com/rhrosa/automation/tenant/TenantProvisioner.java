package com.rhrosa.automation.tenant;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.engine.BotMessages;
import com.rhrosa.automation.engine.FaqItem;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.engine.Vocabulary;

import tools.jackson.databind.json.JsonMapper;

/**
 * Cria uma empresa completa a partir do modelo do ramo (spec 16.5): configurações, plano, módulos, serviços,
 * perguntas (com as automáticas), canal do simulador e o fluxo de atendimento.
 *
 * <p>Usa JDBC de propósito, e é a única classe fora de {@code common} autorizada a isso: a empresa ainda não existe,
 * então não há tenant no contexto para o filtro do Hibernate, e cada linha leva o {@code tenant_id} explícito do
 * registro que acabou de ser criado. Só roda dentro de uma transação de quem chama (tudo ou nada).
 */
@Component
public class TenantProvisioner {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int PSYCHOLOGIST_BASIC_PRICE_CENTS = 1990;
	private static final int ESSENTIAL_PRICE_CENTS = 24_900;
	private static final int ESSENTIAL_SETUP_FEE_CENTS = 80_000;
	private static final int ESSENTIAL_INCLUDED_MESSAGES = 1000;
	private static final int OVERAGE_PRICE_CENTS = 8;
	private static final String TIMEZONE = "America/Sao_Paulo";

	private final JdbcClient jdbc;

	TenantProvisioner(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * O que o operador ajusta no modelo antes de criar (passo 2 do assistente do console); {@code null} em cada campo
	 * mantém o do modelo. {@code messages} é mesclado sobre os textos padrão.
	 */
	public record Overrides(List<BusinessTemplates.Service> services,
			Map<String, List<Map<String, String>>> businessHours, Map<String, String> vocabulary,
			Map<String, String> messages) {

		public static final Overrides NONE = new Overrides(null, null, null, null);
	}

	/** Devolve o id da empresa criada. */
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID provision(String name, String slug, Tenant.BusinessType type) {
		return provision(name, slug, type, TIMEZONE, Overrides.NONE);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public UUID provision(String name, String slug, Tenant.BusinessType type, String timezone, Overrides overrides) {
		BusinessTemplates.Template template = BusinessTemplates.of(type);
		UUID tenantId = UUID.randomUUID();
		jdbc.sql("INSERT INTO tenants (id, name, slug, business_type, timezone, updated_at) "
				+ "VALUES (?, ?, ?, CAST(? AS \"BusinessType\"), ?, now())")
				.params(tenantId, name, slug, type.name(), timezone).update();

		Map<String, List<Map<String, String>>> hours = overrides.businessHours() != null ? overrides.businessHours()
				: BusinessHoursJson.toStored(template.businessHours());
		Map<String, String> messages = new java.util.LinkedHashMap<>(BotMessages.defaultsAsMap());
		if (overrides.messages() != null) {
			messages.putAll(overrides.messages());
		}
		Map<String, String> vocab = overrides.vocabulary() != null ? overrides.vocabulary()
				: vocabulary(template.vocabulary());

		jdbc.sql("INSERT INTO tenant_settings (tenant_id, business_hours, messages, vocabulary, slot_interval_minutes, "
				+ "updated_at) VALUES (?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), ?, now())")
				.params(tenantId, json(hours), json(messages), json(vocab), template.slotIntervalMinutes())
				.update();

		boolean psychologist = type == Tenant.BusinessType.PSYCHOLOGIST;
		jdbc.sql("INSERT INTO tenant_plans (tenant_id, plan, monthly_price_cents, setup_fee_cents, included_messages, "
				+ "overage_price_cents, started_at) VALUES (?, 'ESSENTIAL', ?, ?, ?, ?, CURRENT_DATE)")
				.params(tenantId, psychologist ? PSYCHOLOGIST_BASIC_PRICE_CENTS : ESSENTIAL_PRICE_CENTS,
						psychologist ? 0 : ESSENTIAL_SETUP_FEE_CENTS, psychologist ? 0 : ESSENTIAL_INCLUDED_MESSAGES,
						OVERAGE_PRICE_CENTS)
				.update();

		List<ModuleKey> modules = template.modules();
		for (int order = 0; order < modules.size(); order++) {
			jdbc.sql("INSERT INTO tenant_modules (tenant_id, module_key, sort_order, updated_at) VALUES (?, ?, ?, now())")
					.params(tenantId, modules.get(order).key(), order).update();
		}

		int serviceOrder = 0;
		List<BusinessTemplates.Service> serviceList = overrides.services() != null ? overrides.services()
				: template.services();
		for (BusinessTemplates.Service s : serviceList) {
			jdbc.sql("INSERT INTO services (id, tenant_id, name, description, duration_minutes, price, sort_order, "
					+ "updated_at) VALUES (gen_random_uuid(), ?, ?, ?, ?, CAST(? AS numeric), ?, now())")
					.params(tenantId, s.name(), s.description(), s.durationMinutes(),
							s.price() == null ? null : BigDecimal.valueOf(s.price()), serviceOrder++)
					.update();
		}

		if (modules.contains(ModuleKey.FAQ)) {
			insertFaq(tenantId, template, modules.contains(ModuleKey.SCHEDULING));
		}

		jdbc.sql("INSERT INTO channel_accounts (id, tenant_id, channel_type, external_id, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, 'SIMULATOR', ?, now())").params(tenantId, slug).update();
		jdbc.sql("INSERT INTO automation_flows (id, tenant_id, key, name, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, 'core_v1', 'Atendimento', now())").params(tenantId).update();
		return tenantId;
	}

	/** Teste grátis do cadastro self-service (plano básico). */
	@Transactional(propagation = Propagation.MANDATORY)
	public void startTrial(UUID tenantId, Instant trialEndsAt) {
		jdbc.sql("INSERT INTO subscriptions (tenant_id, trial_ends_at, updated_at) VALUES (?, ?, now())")
				.params(tenantId, Timestamp.from(trialEndsAt)).update();
	}

	private void insertFaq(UUID tenantId, BusinessTemplates.Template template, boolean scheduling) {
		int order = 0;
		for (BusinessTemplates.Faq f : template.faq()) {
			insertFaqRow(tenantId, f.title(), f.answer(), f.keywords(), FaqItem.Source.MANUAL, order++);
		}
		for (AutoFaq auto : autoFaq(template.vocabulary())) {
			// Sem o módulo de agendamento não há serviços a listar: só a pergunta do horário.
			if (scheduling || auto.source() == FaqItem.Source.AUTO_HOURS) {
				insertFaqRow(tenantId, auto.title(), auto.answer(), auto.keywords(), auto.source(), order++);
			}
		}
	}

	private void insertFaqRow(UUID tenantId, String title, String answer, List<String> keywords, FaqItem.Source source,
			int order) {
		jdbc.sql("INSERT INTO faq_entries (id, tenant_id, title, answer, keywords, source, sort_order, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, ?, ?, ARRAY(SELECT jsonb_array_elements_text(CAST(? AS jsonb))), "
				+ "CAST(? AS \"FaqSource\"), ?, now())")
				.params(tenantId, title, answer, json(keywords), source.name(), order).update();
	}

	record AutoFaq(FaqItem.Source source, String title, String answer, List<String> keywords) {
	}

	/** Perguntas com resposta gerada na hora (spec 5.8); o banco guarda só um marcador no lugar do texto. */
	static List<AutoFaq> autoFaq(Vocabulary vocabulary) {
		String services = vocabulary.services().substring(0, 1).toUpperCase(Locale.ROOT) + vocabulary.services().substring(1);
		String title = (services + " e valores");
		return List.of(
				new AutoFaq(FaqItem.Source.AUTO_SERVICES, title.length() > 24 ? title.substring(0, 24) : title,
						"(gerada automaticamente a partir dos serviços ativos)",
						List.of("valor", "valores", "preco", "precos", "quanto custa", vocabulary.services())),
				new AutoFaq(FaqItem.Source.AUTO_HOURS, "Horário de funcionamento",
						"(gerada automaticamente a partir do horário de funcionamento)",
						List.of("horario", "que horas", "funcionamento", "abre", "fecha", "aberto", "atendem")));
	}

	private static Map<String, String> vocabulary(Vocabulary v) {
		return Map.of("customer", v.customer(), "service", v.service(), "services", v.services(), "appointment",
				v.appointment());
	}

	private static String json(Object value) {
		return JSON.writeValueAsString(value);
	}
}
