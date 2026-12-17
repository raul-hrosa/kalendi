package com.rhrosa.automation.billing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.rhrosa.automation.catalog.Addon;
import com.rhrosa.automation.catalog.Plan;

/**
 * Regras de vigência dos itens da assinatura. Upgrade e complemento novo valem na hora; downgrade e remoção valem a
 * partir do fim do período pago. Tudo é guardado por datas: não há tarefa em segundo plano, vale o que está ativo agora.
 */
@Component
public class SubscriptionItems {

	/** O que a psicóloga escolheu: um plano e os complementos que ele aceita. */
	public record Selection(Plan plan, List<Addon> addons) {

		public int totalCents() {
			return plan.getMonthlyPriceCents() + addons.stream().mapToInt(Addon::getMonthlyPriceCents).sum();
		}

		/** Texto da cobrança no provedor: o plano e, se houver, os complementos. */
		public String label() {
			if (addons.isEmpty()) {
				return plan.getName();
			}
			return plan.getName() + " + " + String.join(" + ", addons.stream().map(Addon::getName).toList());
		}
	}

	/** O que a troca mudou, para o histórico e a auditoria. */
	public record Change(boolean planChanged, boolean upgrade, String fromPlan, String toPlan, Instant planEffectiveAt,
			List<String> added, List<String> removed) {

		public boolean isEmpty() {
			return !planChanged && added.isEmpty() && removed.isEmpty();
		}
	}

	private final SubscriptionItemRepository items;

	SubscriptionItems(SubscriptionItemRepository items) {
		this.items = items;
	}

	/** Soma dos itens que seguem valendo nos próximos ciclos: é o valor da assinatura no provedor. */
	public int forwardTotal(UUID tenantId) {
		items.flush();
		return items.findAllByTenantIdOrderByStartsAtAscItemKeyAsc(tenantId).stream().filter(SubscriptionItem::isForward)
				.mapToInt(SubscriptionItem::getPriceCents).sum();
	}

	/** Itens ativos agora (é o que libera recursos). */
	public List<SubscriptionItem> activeAt(UUID tenantId, Instant now) {
		return items.findAllByTenantIdOrderByStartsAtAscItemKeyAsc(tenantId).stream().filter(i -> i.isActiveAt(now))
				.toList();
	}

	/** Itens que ainda importam: ativos agora ou agendados para começar. Os já encerrados ficam só no banco. */
	public List<SubscriptionItem> relevant(UUID tenantId, Instant now) {
		return items.findAllByTenantIdOrderByStartsAtAscItemKeyAsc(tenantId).stream()
				.filter(i -> i.getEndsAt() == null || i.getEndsAt().isAfter(now)).toList();
	}

	/** Cria o item do plano para quem nasceu sem itens (por exemplo, empresa criada pelo console). */
	public void ensureBasePlan(UUID tenantId, Plan plan, Instant now) {
		boolean has = items.findAllByTenantIdOrderByStartsAtAscItemKeyAsc(tenantId).stream()
				.anyMatch(i -> i.getKind() == ItemKind.PLAN);
		if (!has) {
			items.save(new SubscriptionItem(tenantId, ItemKind.PLAN, plan.getKey(), plan.getMonthlyPriceCents(), now));
		}
	}

	/**
	 * Aplica a escolha. {@code periodEnd} é quando as saídas agendadas passam a valer; no teste grátis é "agora", e
	 * qualquer troca vale na hora.
	 */
	public Change change(UUID tenantId, Selection selection, Instant now, Instant periodEnd) {
		List<SubscriptionItem> all = new ArrayList<>(items.findAllByTenantIdOrderByStartsAtAscItemKeyAsc(tenantId));
		String desiredPlan = selection.plan().getKey();

		SubscriptionItem active = all.stream().filter(i -> i.getKind() == ItemKind.PLAN && i.isActiveAt(now)).findFirst()
				.orElse(null);
		SubscriptionItem scheduled = all.stream().filter(i -> i.getKind() == ItemKind.PLAN && i.isScheduled(now))
				.findFirst().orElse(null);

		boolean planChanged = false;
		boolean upgrade = false;
		String from = active == null ? null : active.getItemKey();
		Instant planEffective = now;
		if (active == null) {
			if (scheduled != null) {
				items.delete(scheduled);
			}
			items.save(new SubscriptionItem(tenantId, ItemKind.PLAN, desiredPlan, selection.plan().getMonthlyPriceCents(), now));
			planChanged = true;
			upgrade = true;
		}
		else if (desiredPlan.equals(active.getItemKey())) {
			// Voltou ao plano atual: desfaz um downgrade agendado.
			if (scheduled != null) {
				items.delete(scheduled);
				planChanged = true;
			}
			if (active.getEndsAt() != null) {
				active.reopen();
			}
		}
		else if (scheduled == null || !desiredPlan.equals(scheduled.getItemKey())) {
			if (scheduled != null) {
				items.delete(scheduled);
			}
			upgrade = selection.plan().getMonthlyPriceCents() > active.getPriceCents();
			planEffective = upgrade ? now : periodEnd;
			active.endAt(planEffective);
			items.save(new SubscriptionItem(tenantId, ItemKind.PLAN, desiredPlan, selection.plan().getMonthlyPriceCents(),
					planEffective));
			planChanged = true;
		}

		Set<String> desired = new HashSet<>();
		selection.addons().forEach(a -> desired.add(a.getKey()));
		Set<String> kept = new HashSet<>();
		List<String> removed = new ArrayList<>();
		List<String> added = new ArrayList<>();
		for (SubscriptionItem item : all) {
			if (item.getKind() != ItemKind.ADDON || (item.getEndsAt() != null && !item.getEndsAt().isAfter(now))) {
				continue;
			}
			String key = item.getItemKey();
			if (item.isForward()) {
				if (desired.contains(key)) {
					kept.add(key);
				}
				else if (item.getStartsAt().isAfter(now)) {
					items.delete(item);
					removed.add(key);
				}
				else {
					item.endAt(periodEnd);
					removed.add(key);
				}
			}
			else if (desired.contains(key)) {
				// Tinha a saída agendada e voltou a querer: desfaz.
				item.reopen();
				kept.add(key);
				added.add(key);
			}
		}
		for (Addon addon : selection.addons()) {
			if (!kept.contains(addon.getKey())) {
				items.save(new SubscriptionItem(tenantId, ItemKind.ADDON, addon.getKey(), addon.getMonthlyPriceCents(), now));
				added.add(addon.getKey());
			}
		}
		return new Change(planChanged, upgrade, from, desiredPlan, planEffective, added, removed);
	}
}
