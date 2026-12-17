package com.rhrosa.automation.simulator;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rhrosa.automation.config.AppProperties;

/**
 * JWT HS256 da sessão do simulador, assinado com {@code SIMULATOR_JWT_SECRET} (outro segredo que o do painel) e
 * com audiência própria: um token do painel nunca abre o simulador, nem o contrário.
 */
@Component
class SimulatorTokenService {

	static final String AUDIENCE = "simulator";
	static final Duration TTL = Duration.ofHours(24);

	private final byte[] key;

	SimulatorTokenService(AppProperties props) {
		this.key = props.simulatorJwtSecret().getBytes(StandardCharsets.UTF_8);
	}

	String sign(SimulatorSession session) {
		Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
		JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(session.contactId().toString()).audience(AUDIENCE)
				.issueTime(Date.from(now)).expirationTime(Date.from(now.plus(TTL)))
				.claim("tenantId", session.tenantId().toString())
				.claim("contactId", session.contactId().toString())
				.claim("channelAccountId", session.channelAccountId().toString()).claim("phone", session.phone())
				.build();
		try {
			SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
			jwt.sign(new MACSigner(key));
			return jwt.serialize();
		}
		catch (JOSEException e) {
			throw new IllegalStateException("Falha ao assinar o JWT do simulador", e);
		}
	}

	/** O visitante do token, ou vazio se inválido, expirado, de outra audiência ou com outro algoritmo. */
	Optional<SimulatorSession> verify(String token) {
		try {
			SignedJWT jwt = SignedJWT.parse(token);
			if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new MACVerifier(key))) {
				return Optional.empty();
			}
			JWTClaimsSet claims = jwt.getJWTClaimsSet();
			Date exp = claims.getExpirationTime();
			if (exp == null || !exp.toInstant().isAfter(Instant.now()) || claims.getAudience() == null
					|| !claims.getAudience().contains(AUDIENCE)) {
				return Optional.empty();
			}
			String phone = claims.getStringClaim("phone");
			return phone == null ? Optional.empty()
					: Optional.of(new SimulatorSession(UUID.fromString(claims.getStringClaim("tenantId")),
							UUID.fromString(claims.getStringClaim("contactId")),
							UUID.fromString(claims.getStringClaim("channelAccountId")), phone));
		}
		catch (Exception e) {
			return Optional.empty();
		}
	}
}
