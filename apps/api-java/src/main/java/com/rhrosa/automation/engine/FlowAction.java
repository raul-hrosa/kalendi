package com.rhrosa.automation.engine;

import java.util.Map;

/** O que o runner deve fazer além de enviar as respostas. */
public sealed interface FlowAction {

	record Handoff() implements FlowAction {
	}

	record Close() implements FlowAction {
	}

	/** Encerra a execução atual como concluída e começa outra (usado depois de COMPLETED). */
	record Restart() implements FlowAction {
	}

	record SetContactName(String name) implements FlowAction {
	}

	record Outcome(ModuleKey moduleKey, OutcomeType outcomeType, String refId, Map<String, String> data)
			implements FlowAction {
	}
}
