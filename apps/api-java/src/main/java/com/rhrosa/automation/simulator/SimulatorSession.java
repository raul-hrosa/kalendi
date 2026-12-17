package com.rhrosa.automation.simulator;

import java.util.UUID;

/** O visitante já validado: o token disse quem é, e a cada requisição o canal, a empresa e o contato foram conferidos. */
record SimulatorSession(UUID tenantId, UUID contactId, UUID channelAccountId, String phone) {
}
