package com.rhrosa.automation.platform;

import java.util.UUID;

/** Quem fez a ação no console e de onde, para a auditoria. */
record Actor(UUID userId, String ip) {
}
