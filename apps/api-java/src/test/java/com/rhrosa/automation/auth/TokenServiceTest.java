package com.rhrosa.automation.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rhrosa.automation.config.AppProperties;

class TokenServiceTest {

	private static final String SECRET = "test-jwt-secret-0123456789abcdef-aaaa";
	private static final UUID USER = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID TENANT = UUID.fromString("22222222-2222-2222-2222-222222222222");

	/** Emitido pelo NestJS (jose) com este mesmo segredo, válido por 10 anos. */
	private static final String NEST_TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJ0ZW5hbnRJZCI6IjIyMjIyMjIyLTIyMjItMjIyMi0yMjIyLTIyMjIyMjIyMjIyMiIsInN1YiI6IjExMTExMTExLTExMTEtMTExMS0xMTExLTExMTExMTExMTExMSIsImF1ZCI6InBhbmVsIiwiaXNzIjoicmhyb3NhLWFwaSIsImlhdCI6MTc5NzQ2MTM5NiwiZXhwIjoyMTEyODIxMzk2fQ.jcvRJxIa8ID7OXN4mgTDSNCFXengKvghc5TgyE5sJ18";
	private static final String NEST_SUPPORT_TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJ0ZW5hbnRJZCI6IjIyMjIyMjIyLTIyMjItMjIyMi0yMjIyLTIyMjIyMjIyMjIyMiIsInN1cHBvcnRCeSI6IjExMTExMTExLTExMTEtMTExMS0xMTExLTExMTExMTExMTExMSIsInN1cHBvcnRSZWFzb24iOiJjaGFtYWRvIDQyIiwic3ViIjoiMTExMTExMTEtMTExMS0xMTExLTExMTEtMTExMTExMTExMTExIiwiYXVkIjoicGFuZWwiLCJpc3MiOiJyaHJvc2EtYXBpIiwiaWF0IjoxNzk3NDYxMzk2LCJleHAiOjIxMTI4MjEzOTZ9.jhEjFULi550PlSaPeI6yOD1_Q14kMTL1AmcTg2UmfGw";

	private final TokenService tokens = new TokenService(props(SECRET));

	private static AppProperties props(String secret) {
		return new AppProperties("test", URI.create("http://localhost:3000"), 0, secret, "x".repeat(32), null, "db");
	}

	@Test
	void verifiesATokenIssuedByTheNestApi() {
		PanelClaims claims = tokens.verify(NEST_TOKEN).orElseThrow();
		assertThat(claims.userId()).isEqualTo(USER);
		assertThat(claims.tenantId()).isEqualTo(TENANT);
		assertThat(claims.support()).isNull();
	}

	@Test
	void verifiesASupportTokenIssuedByTheNestApi() {
		PanelClaims claims = tokens.verify(NEST_SUPPORT_TOKEN).orElseThrow();
		assertThat(claims.support()).isEqualTo(new PanelClaims.Support(USER, "chamado 42"));
	}

	@Test
	void signedTokensRoundTrip() {
		TokenService.Issued issued = tokens.sign(USER, TENANT);
		PanelClaims claims = tokens.verify(issued.token()).orElseThrow();
		assertThat(claims.userId()).isEqualTo(USER);
		assertThat(claims.tenantId()).isEqualTo(TENANT);
		assertThat(claims.exp()).isEqualTo(issued.expiresAt().getEpochSecond());
		assertThat(claims.exp() - claims.iat()).isEqualTo(12 * 3600);
	}

	@Test
	void aTokenWithoutTenantHasNoTenantClaim() {
		assertThat(tokens.verify(tokens.sign(USER, null).token()).orElseThrow().tenantId()).isNull();
	}

	@Test
	void supportTokensLastSixtyMinutesAndCarryTheReason() {
		PanelClaims claims = tokens.verify(tokens.signSupport(USER, TENANT, "motivo").token()).orElseThrow();
		assertThat(claims.exp() - claims.iat()).isEqualTo(3600);
		assertThat(claims.support()).isEqualTo(new PanelClaims.Support(USER, "motivo"));
	}

	@Test
	void rejectsATokenSignedWithAnotherSecret() {
		TokenService other = new TokenService(props("outro-segredo-0123456789abcdef-zzzzzz"));
		assertThat(tokens.verify(other.sign(USER, TENANT).token())).isEmpty();
	}

	@Test
	void rejectsTamperedTokens() {
		String token = tokens.sign(USER, TENANT).token();
		String[] parts = token.split("\\.");
		String forged = parts[0] + "." + java.util.Base64.getUrlEncoder().withoutPadding()
				.encodeToString("{\"sub\":\"x\"}".getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
		assertThat(tokens.verify(forged)).isEmpty();
		assertThat(tokens.verify("lixo")).isEmpty();
		assertThat(tokens.verify("")).isEmpty();
	}

	@Test
	void rejectsAnUnsignedAlgNoneToken() {
		String header = java.util.Base64.getUrlEncoder().withoutPadding()
				.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
		String body = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
				("{\"sub\":\"" + USER + "\",\"aud\":\"panel\",\"iss\":\"rhrosa-api\",\"exp\":4102444800}")
						.getBytes(StandardCharsets.UTF_8));
		assertThat(tokens.verify(header + "." + body + ".")).isEmpty();
	}

	@Test
	void rejectsExpiredWrongAudienceAndWrongIssuer() throws Exception {
		assertThat(tokens.verify(custom(USER, "panel", "rhrosa-api", -60))).isEmpty();
		assertThat(tokens.verify(custom(USER, "simulator", "rhrosa-api", 600))).isEmpty();
		assertThat(tokens.verify(custom(USER, "panel", "outro", 600))).isEmpty();
		assertThat(tokens.verify(custom(USER, "panel", "rhrosa-api", 600))).isPresent();
	}

	private static String custom(UUID sub, String audience, String issuer, long ttlSeconds) throws Exception {
		JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(sub.toString()).audience(audience).issuer(issuer)
				.issueTime(new Date()).expirationTime(new Date(System.currentTimeMillis() + ttlSeconds * 1000)).build();
		SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
		jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
		return jwt.serialize();
	}
}
