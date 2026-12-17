package com.rhrosa.automation.mail;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class MailConfig {

	@Bean
	Mailer mailer(MailProperties props) {
		return props.resendConfigured()
				? new ResendMailer(props.resendApiKey(), props.from(), ResendMailer.ENDPOINT, ResendMailer.TIMEOUT)
				: new ConsoleMailer();
	}
}
