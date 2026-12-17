package com.rhrosa.automation.messaging;

/** Falha de envio; {@code retryable} diz se vale tentar de novo (spec 4.5, falhas). */
public class ChannelSendException extends Exception {

	private final boolean retryable;

	public ChannelSendException(String message, boolean retryable) {
		super(message);
		this.retryable = retryable;
	}

	public boolean isRetryable() {
		return retryable;
	}
}
