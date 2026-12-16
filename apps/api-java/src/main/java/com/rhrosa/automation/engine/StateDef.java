package com.rhrosa.automation.engine;

/** Um estado do fluxo: como se desenha e como trata a próxima entrada. */
public interface StateDef {

	/** Módulo dono do estado; nulo no núcleo. Estado de módulo desligado volta ao menu. */
	default ModuleKey module() {
		return null;
	}

	Rendered render(Turn turn);

	/** {@code null} = entrada inválida neste estado. */
	Goto handle(Turn turn, Resolved input);
}
