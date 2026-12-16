package com.rhrosa.automation.engine;

import java.util.List;

/**
 * Para onde ir depois de tratar uma entrada. {@code prefix} vai antes do conteúdo do próximo estado, no mesmo
 * balão; {@code replies} prontas dispensam desenhar o próximo estado (estados finais).
 */
public record Goto(String to, String prefix, List<Outbound> replies) {

	public static Goto to(String state) {
		return new Goto(state, null, null);
	}

	public static Goto to(String state, String prefix) {
		return new Goto(state, prefix, null);
	}
}
