package com.rhrosa.automation.support;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.mail.Mailer;

/** Guarda o que seria enviado, para os testes lerem o link do e-mail. Um só objeto, compartilhado pelo contexto. */
public class RecordingMailer implements Mailer {

	private final List<MailMessage> sent = new CopyOnWriteArrayList<>();
	private volatile long delayMillis;
	private volatile boolean failing;

	@Override
	public void send(MailMessage message) {
		if (delayMillis > 0) {
			try {
				Thread.sleep(delayMillis);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		if (failing) {
			throw new com.rhrosa.automation.mail.MailException("provedor fora do ar");
		}
		sent.add(message);
	}

	public List<MailMessage> sent() {
		return List.copyOf(sent);
	}

	public List<MailMessage> sentTo(String email) {
		return sent.stream().filter(m -> m.to().equals(email)).toList();
	}

	public MailMessage last(Predicate<MailMessage> filter) {
		return sent.stream().filter(filter).reduce((first, second) -> second).orElseThrow();
	}

	public void reset() {
		sent.clear();
		delayMillis = 0;
		failing = false;
	}

	public void delaySends(long millis) {
		this.delayMillis = millis;
	}

	public void failSends(boolean failing) {
		this.failing = failing;
	}

	@TestConfiguration(proxyBeanMethods = false)
	public static class Config {

		@Bean
		@Primary
		RecordingMailer recordingMailer() {
			return new RecordingMailer();
		}
	}
}
