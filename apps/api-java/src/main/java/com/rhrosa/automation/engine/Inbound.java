package com.rhrosa.automation.engine;

/** O que chega de um canal: texto digitado ou escolha de botão/item de lista. */
public sealed interface Inbound {

	record Text(String text) implements Inbound {
	}

	record Option(String optionId, String title) implements Inbound {
	}
}
