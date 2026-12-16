package com.rhrosa.automation.services;

final class ServiceFields {

	private ServiceFields() {
	}

	static String blankToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}
}
