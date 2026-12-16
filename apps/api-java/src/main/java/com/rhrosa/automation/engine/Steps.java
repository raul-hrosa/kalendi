package com.rhrosa.automation.engine;

import java.time.Instant;
import java.util.List;

/** Entrada e saída de um passo do fluxo, e os estados do núcleo. */
public final class Steps {

	private Steps() {
	}

	public static final String MAIN_MENU = "MAIN_MENU";
	public static final String HUMAN_HANDOFF = "HUMAN_HANDOFF";
	public static final String CLOSED = "CLOSED";

	public record Args(String state, FlowContext context, Inbound input, Instant now, TenantInfo tenant,
			ContactInfo contact, Ports.Deps deps) {
	}

	public record Result(String state, FlowContext context, List<Outbound> replies, List<FlowAction> actions) {
	}

	/** Estados em que o bot não responde mais nada. */
	public static boolean isTerminal(String state) {
		return HUMAN_HANDOFF.equals(state) || CLOSED.equals(state);
	}
}
