package com.rhrosa.automation.demo;

import java.util.LinkedHashMap;
import java.util.Map;

/** Quantos registros a restauração criou. */
public record DemoResult(int contacts, int conversations, int messages, int appointments, int series) {

	/** Só contagens: é o que vai para a auditoria e para a resposta do console (nunca dado de paciente). */
	public Map<String, Integer> counts() {
		Map<String, Integer> out = new LinkedHashMap<>();
		out.put("contacts", contacts);
		out.put("conversations", conversations);
		out.put("messages", messages);
		out.put("appointments", appointments);
		if (series > 0) {
			out.put("series", series);
		}
		return out;
	}
}
