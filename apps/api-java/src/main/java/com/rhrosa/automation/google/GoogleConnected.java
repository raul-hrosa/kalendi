package com.rhrosa.automation.google;

import java.util.UUID;

/** Uma empresa acabou de conectar a conta Google: o {@link MeetService} completa os links que faltam. */
record GoogleConnected(UUID tenantId) {
}
