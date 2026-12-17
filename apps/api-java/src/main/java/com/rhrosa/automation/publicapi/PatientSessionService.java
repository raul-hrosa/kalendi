package com.rhrosa.automation.publicapi;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rhrosa.automation.config.AppProperties;

/** Sessão do paciente: JWT próprio (audience {@code patient}), por psicólogo e por e-mail, em cookie httpOnly de 30 dias. */
@Component
class PatientSessionService {

	static final String COOKIE = "psy_patient";
	static final String AUDIENCE = "patient";
	private static final String ISSUER = "rhrosa-api";
	static final Duration TTL = Duration.ofDays(30);

	private final byte[] key;
	private final boolean secure;

	PatientSessionService(AppProperties props) {
		this.key = props.jwtSecret().getBytes(StandardCharsets.UTF_8);
		this.secure = props.production();
	}

	String sign(PatientClaims claims) {
		try {
			Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
			JWTClaimsSet set = new JWTClaimsSet.Builder().subject(claims.email()).audience(AUDIENCE).issuer(ISSUER)
					.claim("tenantId", claims.tenantId().toString()).claim("email", claims.email()).issueTime(Date.from(now))
					.expirationTime(Date.from(now.plus(TTL))).build();
			SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), set);
			jwt.sign(new MACSigner(key));
			return jwt.serialize();
		}
		catch (JOSEException e) {
			throw new IllegalStateException("Falha ao assinar o JWT do paciente", e);
		}
	}

	/** Claims do cookie, ou vazio se inválido, vencido ou de outra audiência (o JWT do painel não serve). */
	Optional<PatientClaims> verify(String token) {
		if (token == null || token.isBlank()) {
			return Optional.empty();
		}
		try {
			SignedJWT jwt = SignedJWT.parse(token);
			if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new MACVerifier(key))) {
				return Optional.empty();
			}
			JWTClaimsSet claims = jwt.getJWTClaimsSet();
			Date exp = claims.getExpirationTime();
			if (exp == null || !exp.toInstant().isAfter(Instant.now()) || !ISSUER.equals(claims.getIssuer())
					|| claims.getAudience() == null || !claims.getAudience().contains(AUDIENCE)) {
				return Optional.empty();
			}
			String tenantId = claims.getStringClaim("tenantId");
			String email = claims.getStringClaim("email");
			if (tenantId == null || email == null) {
				return Optional.empty();
			}
			return Optional.of(new PatientClaims(UUID.fromString(tenantId), email));
		}
		catch (Exception e) {
			return Optional.empty();
		}
	}

	ResponseCookie cookie(String token) {
		return base(token).maxAge(TTL).build();
	}

	ResponseCookie clearCookie() {
		return base("").maxAge(Duration.ZERO).build();
	}

	private ResponseCookie.ResponseCookieBuilder base(String value) {
		return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(secure).sameSite("Lax").path("/");
	}
}
