package com.rhrosa.automation.publicapi;

import java.util.UUID;

/** Empresa de um endereço público (só o que o link precisa). */
record PublicTenant(UUID id, String name, String slug, java.time.ZoneId timezone) {
}
