package com.rhrosa.automation.usage;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Medição de consumo do WhatsApp (spec 3.18 e 4.5, custos). É uma estimativa para o painel e o console; a fatura
 * oficial é a da Meta.
 *
 * <p>
 * Por número (canal), mês e categoria: {@code delivered_count} = mensagens entregues (inclui as gratuitas);
 * {@code free_count} = min(entregues, franquia gratuita da categoria); {@code estimated_cost_cents} =
 * round(pagas × preço em décimos de centavo / 10). O custo é recalculado sobre o total acumulado, e não somando
 * centavos por mensagem, então o arredondamento não acumula erro: 1.000 mensagens pagas a R$ 0,035 dão R$ 35,00.
 */
@Component
public class UsageMeter {

	private record Pricing(int freePerMonth, int priceDeciCents) {
	}

	private static Pricing pricing(BillableCategory category) {
		return switch (category) {
			// respostas dentro da janela de 24h: 1.000 grátis por número por mês; depois ~R$ 0,035
			case SERVICE -> new Pricing(1000, 35);
			// templates: sem franquia
			case UTILITY, AUTHENTICATION -> new Pricing(0, 35);
			case MARKETING -> new Pricing(0, 320);
		};
	}

	private final JdbcClient jdbc;

	UsageMeter(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Custo estimado em centavos para o total entregue no mês. */
	public static int estimateCostCents(BillableCategory category, int deliveredCount) {
		Pricing p = pricing(category);
		int paid = Math.max(0, deliveredCount - p.freePerMonth());
		return Math.round((float) paid * p.priceDeciCents() / 10);
	}

	/** Mês {@code YYYY-MM} de um instante, no fuso da empresa. */
	public static String period(Instant at, ZoneId zone) {
		return YearMonth.from(at.atZone(zone)).toString();
	}

	/**
	 * Soma uma mensagem entregue ao contador do mês, numa única instrução (sem corrida entre webhooks simultâneos).
	 * É SQL nativo de propósito: o upsert atômico não existe em JPQL, e o tenant vai explícito.
	 */
	public void countDelivery(UUID tenantId, UUID channelAccountId, String period, BillableCategory category) {
		Pricing p = pricing(category);
		jdbc.sql("""
				INSERT INTO usage_counters AS u
				  (tenant_id, channel_account_id, period, category, delivered_count, free_count, estimated_cost_cents, updated_at)
				VALUES (:tenant, :channel, :period, CAST(:category AS "BillableCategory"), 1, LEAST(1, :free), :cost, now())
				ON CONFLICT (channel_account_id, period, category) DO UPDATE SET
				  delivered_count = u.delivered_count + 1,
				  free_count = LEAST(u.delivered_count + 1, :free),
				  estimated_cost_cents = ROUND(GREATEST(u.delivered_count + 1 - :free, 0) * CAST(:price AS numeric) / 10)::int,
				  updated_at = now()""")
				.param("tenant", tenantId).param("channel", channelAccountId).param("period", period)
				.param("category", category.name()).param("free", p.freePerMonth())
				.param("cost", estimateCostCents(category, 1)).param("price", p.priceDeciCents()).update();
	}
}
