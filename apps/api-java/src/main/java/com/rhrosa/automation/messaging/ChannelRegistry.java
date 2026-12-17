package com.rhrosa.automation.messaging;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.rhrosa.automation.conversations.ChannelType;

/** Os canais que sabem enviar, por tipo. */
@Component
class ChannelRegistry {

	private final Map<ChannelType, ChannelAdapter> adapters = new EnumMap<>(ChannelType.class);

	ChannelRegistry(List<ChannelAdapter> all) {
		all.forEach(a -> adapters.put(a.type(), a));
	}

	Optional<ChannelAdapter> find(ChannelType type) {
		return Optional.ofNullable(adapters.get(type));
	}
}
