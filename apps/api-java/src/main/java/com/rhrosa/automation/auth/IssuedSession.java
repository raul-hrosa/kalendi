package com.rhrosa.automation.auth;

import java.time.Instant;

/** Sessão aberta: o corpo da resposta, o token (vai no cookie) e quando ele expira. */
public record IssuedSession(SessionResponse session, String token, Instant expiresAt) {
}
