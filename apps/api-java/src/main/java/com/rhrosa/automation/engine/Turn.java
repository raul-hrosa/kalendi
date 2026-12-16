package com.rhrosa.automation.engine;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Tudo o que um estado recebe. {@code ctx} e {@code actions} são mutáveis durante o passo. */
public final class Turn {

	public final TenantInfo tenant;
	public final ContactInfo contact;
	public final Ports.Deps deps;
	public final Instant now;
	public FlowContext ctx;
	public final List<FlowAction> actions = new ArrayList<>();

	Turn(TenantInfo tenant, ContactInfo contact, Ports.Deps deps, Instant now, FlowContext ctx) {
		this.tenant = tenant;
		this.contact = contact;
		this.deps = deps;
		this.now = now;
		this.ctx = ctx.copy();
	}

	/** Texto com o vocabulário da empresa aplicado. */
	public String t(String template) {
		Vocabulary v = tenant.vocabulary();
		return BotMessages.fill(template, Map.of("tenantName", tenant.name(), "customer", v.customer(), "service",
				v.service(), "services", v.services(), "appointment", v.appointment()));
	}
}
