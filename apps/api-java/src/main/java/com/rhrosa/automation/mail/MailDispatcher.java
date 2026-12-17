package com.rhrosa.automation.mail;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * Envia e-mail fora da requisição, em thread virtual: um provedor lento não segura a resposta nem o tempo dela
 * revela nada (ex.: se o e-mail tem conta). Falha de envio só vai para o log, sem destinatário nem chave.
 */
@Component
public class MailDispatcher implements DisposableBean {

	private static final Logger log = LoggerFactory.getLogger(MailDispatcher.class);

	private final Mailer mailer;
	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	MailDispatcher(Mailer mailer) {
		this.mailer = mailer;
	}

	public void send(MailMessage message) {
		runAsync("e-mail", () -> mailer.send(message));
	}

	/** Trabalho em segundo plano; o que falhar é registrado e não chega a quem pediu. */
	public void runAsync(String what, Runnable task) {
		executor.execute(() -> {
			try {
				task.run();
			} catch (RuntimeException e) {
				log.warn("Falha em segundo plano ({}): {}", what, e.getClass().getSimpleName() + ": " + e.getMessage());
			}
		});
	}

	@Override
	public void destroy() {
		executor.close();
	}
}
