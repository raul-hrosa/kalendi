package com.rhrosa.automation.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Argon2id com os mesmos parâmetros do NestJS (m=19456, t=2, p=1, o padrão OWASP). Lê os hashes que o
 * NestJS já gravou, porque o formato PHC carrega os parâmetros.
 */
@Configuration
class PasswordConfig {

	@Bean
	PasswordEncoder passwordEncoder() {
		return new Argon2PasswordEncoder(16, 32, 1, 19_456, 2);
	}
}
