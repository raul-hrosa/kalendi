package com.rhrosa.automation.engine;

/** Módulos disponíveis (spec 5.0). O {@code key} é o valor gravado no banco e no contrato. */
public enum ModuleKey {
	SCHEDULING("scheduling"), FAQ("faq");

	private final String key;

	ModuleKey(String key) {
		this.key = key;
	}

	public String key() {
		return key;
	}

	public static ModuleKey ofKey(String key) {
		for (ModuleKey module : values()) {
			if (module.key.equals(key)) {
				return module;
			}
		}
		throw new IllegalArgumentException("Módulo inválido: " + key);
	}
}
