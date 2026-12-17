package com.rhrosa.automation.appointments;

import java.net.URI;

/** Link de reunião online: só https (nunca javascript: nem texto solto), até 500 caracteres. */
public final class MeetUrl {

	public static final int MAX = 500;
	public static final String REGEX = "^https://[^\\s/?#]+[^\\s]*$";
	public static final String MESSAGE = "Use um link https válido";

	private MeetUrl() {
	}

	public static boolean valid(String value) {
		if (value == null || value.length() > MAX || !value.matches(REGEX)) {
			return false;
		}
		try {
			URI uri = URI.create(value);
			return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
		}
		catch (IllegalArgumentException e) {
			return false;
		}
	}
}
