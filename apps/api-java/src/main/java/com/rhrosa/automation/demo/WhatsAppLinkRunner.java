package com.rhrosa.automation.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
class WhatsAppLinkRunner implements ApplicationRunner {

	private static final Logger LOG = LoggerFactory.getLogger(WhatsAppLinkRunner.class);

	private final WhatsAppLinkProperties props;
	private final WhatsAppLink link;

	WhatsAppLinkRunner(WhatsAppLinkProperties props, WhatsAppLink link) {
		this.props = props;
		this.link = link;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (props.link() == null) {
			return;
		}
		if (props.phoneNumberId() == null) {
			throw new IllegalStateException("Defina WHATSAPP_PHONE_NUMBER_ID para ligar o WhatsApp (veja .env.example)");
		}
		var result = link.link(props.link(), props.phoneNumberId(), props.businessAccountId());
		LOG.info("WhatsApp ligado a {} (conta {}, número {}, token {})", result.tenantName(), result.accountId(),
				WhatsAppLink.tail(props.phoneNumberId()),
				result.tokenSealed() ? "criptografado no banco" : "do ambiente (não gravado)");
	}
}
