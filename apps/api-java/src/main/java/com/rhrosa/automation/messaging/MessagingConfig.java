package com.rhrosa.automation.messaging;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class MessagingConfig {

	/**
	 * Onde o runner das conversas roda: uma thread virtual por tarefa. Esperar o banco ou um canal lento não
	 * segura uma thread de plataforma.
	 */
	@Bean(destroyMethod = "close")
	ExecutorService conversationExecutor() {
		return Executors.newVirtualThreadPerTaskExecutor();
	}
}
