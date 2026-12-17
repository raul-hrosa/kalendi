package com.rhrosa.automation.messaging;

import org.springframework.stereotype.Component;

import com.rhrosa.automation.conversations.ChannelType;
import com.rhrosa.automation.engine.Outbound;

/**
 * No simulador, enviar é só gravar: o navegador busca as mensagens por polling (spec 4.4). A gravação já foi feita
 * por {@link OutboundMessages}, então aqui não há nada a fazer.
 */
@Component
class SimulatorChannel implements ChannelAdapter {

	@Override
	public ChannelType type() {
		return ChannelType.SIMULATOR;
	}

	@Override
	public SendResult send(Target target, Outbound content) {
		return SendResult.none();
	}
}
