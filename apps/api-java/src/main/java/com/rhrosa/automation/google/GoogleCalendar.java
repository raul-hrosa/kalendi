package com.rhrosa.automation.google;

import java.time.Instant;

/** Porta do Google Agenda: o resto da API só conhece esta interface. */
public interface GoogleCalendar {

	record When(Instant startsAt, Instant endsAt, String timezone) {
	}

	record Identity(String refreshToken, String googleEmail) {
	}

	record Created(String eventId, String meetUrl) {
	}

	String buildAuthUrl(String state);

	Identity exchangeCode(String code);

	Created createMeetEvent(String refreshToken, When when, String requestId);

	/** Evento que já não existe (404 ou 410): {@link EventGone}. */
	void moveEvent(String refreshToken, String eventId, When when);

	/** Evento que já não existe (404 ou 410) conta como apagado. */
	void deleteEvent(String refreshToken, String eventId);

	/** Nunca falha: revogar é um favor ao usuário. */
	void revoke(String refreshToken);

	class GoogleException extends RuntimeException {

		GoogleException(String message) {
			super(message);
		}
	}

	/** O Google recusou o acesso (invalid_grant, permissão retirada): é preciso reconectar. */
	final class AuthRevoked extends GoogleException {

		AuthRevoked(String message) {
			super(message);
		}
	}

	/** O evento não existe mais no Google (404 ou 410 ao mover). */
	final class EventGone extends GoogleException {

		EventGone(String message) {
			super(message);
		}
	}

	/** Limite de uso, erro do Google ou da rede: tentar de novo mais tarde. */
	final class Temporary extends GoogleException {

		Temporary(String message) {
			super(message);
		}
	}
}
