package com.rhrosa.automation.google;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class GoogleConfig {

	/** Só existe quando a instalação tem as credenciais do Google; sem ela, o Meet automático fica desligado. */
	@Bean
	@ConditionalOnExpression("'${google.client-id:}' != '' and '${google.client-secret:}' != '' and '${google.redirect-uri:}' != ''")
	GoogleCalendar googleCalendar(GoogleProperties props) {
		return new GoogleHttpCalendar(props);
	}
}
