package com.rhrosa.automation.auth;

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

/** JWT HS256 do painel, no mesmo formato do NestJS (aud {@code panel}, iss {@code rhrosa-api}). */
@Component
public class TokenService {

	public static final String AUDIENCE = "panel";
	static final String ISSUER = "rhrosa-api";
	public static final Duration SESSION_TTL = Duration.ofHours(12);
	/** Sessão de suporte da RHROSA (spec 16.4). */
	public static final Duration SUPPORT_TTL = Duration.ofMinutes(60);

	/** Token emitido e o instante em que expira. */
	public record Issued(String token, Instant expiresAt) {
	}

	private final byte[] key;

	TokenService(AppProperties props) {
		this.key = props.jwtSecret().getBytes(StandardCharsets.UTF_8);
	}

	public Issued sign(UUID userId, UUID tenantId) {
		JWTClaimsSet.Builder claims = base(userId, SESSION_TTL);
		if (tenantId != null) {
			claims.claim("tenantId", tenantId.toString());
		}
		return sign(claims);
	}

	/** O operador entra no painel da empresa por 60 minutos, sem vínculo; toda auditoria sai marcada. */
	public Issued signSupport(UUID operatorId, UUID tenantId, String reason) {
		return sign(base(operatorId, SUPPORT_TTL).claim("tenantId", tenantId.toString())
				.claim("supportBy", operatorId.toString()).claim("supportReason", reason));
	}

	/** Claims do token, ou vazio se inválido, expirado, de outra audiência ou com outro algoritmo. */
	public Optional<PanelClaims> verify(String token) {
		try {
			SignedJWT jwt = SignedJWT.parse(token);
			if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new MACVerifier(key))) {
				return Optional.empty();
			}
			JWTClaimsSet claims = jwt.getJWTClaimsSet();
			Date exp = claims.getExpirationTime();
			if (exp == null || !exp.toInstant().isAfter(Instant.now()) || !ISSUER.equals(claims.getIssuer())
					|| claims.getAudience() == null || !claims.getAudience().contains(AUDIENCE)
					|| claims.getSubject() == null) {
				return Optional.empty();
			}
			UUID userId = UUID.fromString(claims.getSubject());
			UUID tenantId = uuidClaim(claims, "tenantId");
			UUID supportBy = uuidClaim(claims, "supportBy");
			String reason = claims.getStringClaim("supportReason");
			PanelClaims.Support support = supportBy != null && tenantId != null
					? new PanelClaims.Support(supportBy, reason == null ? "" : reason) : null;
			Date iat = claims.getIssueTime();
			return Optional.of(new PanelClaims(userId, tenantId, iat == null ? 0 : iat.getTime() / 1000,
					exp.getTime() / 1000, support));
		} catch (Exception e) {
			return Optional.empty();
		}
	}

	private static UUID uuidClaim(JWTClaimsSet claims, String name) throws java.text.ParseException {
		String value = claims.getStringClaim(name);
		return value == null ? null : UUID.fromString(value);
	}

	private static JWTClaimsSet.Builder base(UUID userId, Duration ttl) {
		Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
		return new JWTClaimsSet.Builder().subject(userId.toString()).audience(AUDIENCE).issuer(ISSUER)
				.issueTime(Date.from(now)).expirationTime(Date.from(now.plus(ttl)));
	}

	private Issued sign(JWTClaimsSet.Builder builder) {
		try {
			JWTClaimsSet claims = builder.build();
			SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
			jwt.sign(new MACSigner(key));
			return new Issued(jwt.serialize(), claims.getExpirationTime().toInstant());
		} catch (JOSEException e) {
			throw new IllegalStateException("Falha ao assinar o JWT", e);
		}
	}
}
