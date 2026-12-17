package com.rhrosa.automation.automation;

import java.util.List;
import java.util.UUID;

import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.engine.FlowContext;

/** Execução com o contexto bruto do motor e as mudanças de etapa, em ordem (contrato executionDetailSchema). */
public record ExecutionDetail(UUID id, String currentStep, ExecutionStatus status, String startedAt, String updatedAt,
		String expiresAt, UUID conversationId, FlowContext context, List<Event> events) {

	public record Event(UUID id, String fromStep, String toStep, EventReason reason, String createdAt) {

		static Event of(AutomationEvent e) {
			return new Event(e.getId(), e.getFromStep(), e.getToStep(), e.getReason(), Iso.format(e.getCreatedAt()));
		}
	}

	static ExecutionDetail of(AutomationExecution e, List<AutomationEvent> events) {
		return new ExecutionDetail(e.getId(), e.getCurrentStep(), e.getStatus(), Iso.format(e.getStartedAt()),
				Iso.format(e.getUpdatedAt()), Iso.format(e.getExpiresAt()), e.getConversationId(), e.getContext(),
				events.stream().map(Event::of).toList());
	}
}
