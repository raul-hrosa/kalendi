package com.rhrosa.automation.engine;

import java.util.List;

/** O que o sistema envia por um canal. Cada canal desenha à sua maneira. */
public sealed interface Outbound {

	String text();

	/** Mesmo conteúdo com outro texto (usado ao juntar um aviso no mesmo balão). */
	Outbound withText(String text);

	record Button(String id, String title) {
	}

	record Item(String id, String title, String description) {
		public Item(String id, String title) {
			this(id, title, null);
		}
	}

	record Plain(String text) implements Outbound {
		@Override
		public Outbound withText(String newText) {
			return new Plain(newText);
		}
	}

	record Buttons(String text, List<Button> buttons) implements Outbound {
		@Override
		public Outbound withText(String newText) {
			return new Buttons(newText, buttons);
		}
	}

	record Choices(String text, String buttonLabel, List<Item> items) implements Outbound {
		@Override
		public Outbound withText(String newText) {
			return new Choices(newText, buttonLabel, items);
		}
	}
}
