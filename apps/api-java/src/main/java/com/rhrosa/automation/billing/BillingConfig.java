package com.rhrosa.automation.billing;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class BillingConfig {

	@Bean
	BillingGateway billingGateway(BillingProperties props) {
		return props.asaasApiKey() == null ? new UnconfiguredBillingGateway()
				: new AsaasGateway(props.asaasApiKey(), props.asaasBaseUrl());
	}
}
