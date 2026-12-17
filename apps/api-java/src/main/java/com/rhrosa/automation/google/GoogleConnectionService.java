package com.rhrosa.automation.google;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.channels.ChannelSecrets;
import com.rhrosa.automation.channels.whatsapp.WhatsAppProperties;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.config.AppProperties;

/**
 * Conta Google conectada pelo administrador: OAuth, estado assinado e refresh token cifrado (spec 7.12). O refresh
 * token usa a mesma chave dos tokens de canal ({@code CHANNEL_SECRETS_KEY}).
 */
@Service
public class GoogleConnectionService {

	private static final Logger log = LoggerFactory.getLogger(GoogleConnectionService.class);
	private static final String STATE_AUDIENCE = "google-state";
	private static final long STATE_TTL_SECONDS = 600;

	/** O que o painel mostra: se a instalação tem Google, e o estado da conexão desta empresa. */
	public record Status(boolean available, String status, String googleEmail) {
	}

	private final GoogleConnectionRepository connections;
	private final ObjectProvider<GoogleCalendar> calendar;
	private final AppProperties app;
	private final WhatsAppProperties channels;
	private final ApplicationEventPublisher events;

	GoogleConnectionService(GoogleConnectionRepository connections, ObjectProvider<GoogleCalendar> calendar,
			AppProperties app, WhatsAppProperties channels, ApplicationEventPublisher events) {
		this.connections = connections;
		this.calendar = calendar;
		this.app = app;
		this.channels = channels;
		this.events = events;
	}

	boolean available() {
		return calendar.getIfAvailable() != null;
	}

	public Status status(UUID tenantId) {
		Optional<GoogleConnection> row = connections.findByTenantId(tenantId);
		return new Status(available(), row.map(c -> c.getStatus().name()).orElse("NOT_CONNECTED"),
				row.map(GoogleConnection::getGoogleEmail).orElse(null));
	}

	/** Só ADMIN: a URL de consentimento do Google, com um estado assinado que amarra o retorno a quem pediu. */
	public String connectUrl(AuthInfo auth) {
		assertAdmin(auth);
		GoogleCalendar google = calendar.getIfAvailable();
		if (google == null) {
			throw unavailable();
		}
		Instant now = Instant.now();
		JWTClaimsSet claims = new JWTClaimsSet.Builder().audience(STATE_AUDIENCE).claim("tid", auth.tenantId().toString())
				.claim("uid", auth.userId().toString()).issueTime(Date.from(now))
				.expirationTime(Date.from(now.plusSeconds(STATE_TTL_SECONDS))).build();
		try {
			SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
			jwt.sign(new MACSigner(app.jwtSecret().getBytes(StandardCharsets.UTF_8)));
			return google.buildAuthUrl(jwt.serialize());
		}
		catch (com.nimbusds.jose.JOSEException e) {
			throw new IllegalStateException("Falha ao assinar o estado do OAuth", e);
		}
	}

	/** {@code true} quando conectou; qualquer problema é {@code false} (a tela mostra um aviso). */
	public boolean handleCallback(AuthInfo auth, String code, String state) {
		GoogleCalendar google = calendar.getIfAvailable();
		if (google == null || code == null || code.isBlank() || state == null || state.isBlank()
				|| auth.role() != MembershipRole.ADMIN || auth.tenantId() == null) {
			return false;
		}
		try {
			SignedJWT jwt = SignedJWT.parse(state);
			JWTClaimsSet claims = jwt.getJWTClaimsSet();
			if (!jwt.verify(new MACVerifier(app.jwtSecret().getBytes(StandardCharsets.UTF_8)))
					|| !claims.getAudience().equals(java.util.List.of(STATE_AUDIENCE))
					|| claims.getExpirationTime() == null || claims.getExpirationTime().before(new Date())
					|| !auth.tenantId().toString().equals(claims.getClaim("tid"))
					|| !auth.userId().toString().equals(claims.getClaim("uid"))) {
				return false;
			}
			GoogleCalendar.Identity identity = google.exchangeCode(code);
			String sealed = ChannelSecrets.encrypt(identity.refreshToken(), secretsKey());
			save(auth.tenantId(), identity.googleEmail(), sealed);
			events.publishEvent(new GoogleConnected(auth.tenantId()));
			return true;
		}
		catch (Exception e) {
			log.warn("Retorno do Google recusado: {}", e.getMessage());
			return false;
		}
	}

	private void save(UUID tenantId, String email, String sealed) {
		GoogleConnection row = connections.findByTenantId(tenantId).orElse(null);
		if (row == null) {
			connections.save(new GoogleConnection(tenantId, email, sealed));
		}
		else {
			row.reconnect(email, sealed);
			connections.save(row);
		}
	}

	/** Só ADMIN. Revoga no Google e apaga a conexão; os eventos já criados ficam. */
	@Transactional
	public void disconnect(AuthInfo auth) {
		assertAdmin(auth);
		GoogleConnection row = connections.findByTenantId(auth.tenantId()).orElse(null);
		if (row == null) {
			return;
		}
		GoogleCalendar google = calendar.getIfAvailable();
		if (google != null) {
			google.revoke(ChannelSecrets.decrypt(row.getRefreshTokenSealed(), secretsKey()));
		}
		connections.deleteByTenantId(auth.tenantId());
	}

	/** O refresh token em claro, só para conexões CONNECTED. */
	public Optional<String> load(UUID tenantId) {
		return connections.findByTenantId(tenantId).filter(c -> c.getStatus() == GoogleConnectionStatus.CONNECTED)
				.map(c -> ChannelSecrets.decrypt(c.getRefreshTokenSealed(), secretsKey()));
	}

	@Transactional
	public void markBroken(UUID tenantId) {
		connections.setStatus(tenantId, GoogleConnectionStatus.BROKEN);
	}

	/** Sem a chave de cifra não dá para guardar o refresh token: a função fica indisponível. */
	private String secretsKey() {
		String key = channels.secretsKey();
		if (key == null) {
			throw unavailable();
		}
		return key;
	}

	private static void assertAdmin(AuthInfo auth) {
		if (auth.role() != MembershipRole.ADMIN || auth.tenantId() == null) {
			throw new AppException(ErrorCode.FORBIDDEN, "Só quem administra a conta pode conectar o Google",
					HttpStatus.FORBIDDEN, null);
		}
	}

	static AppException unavailable() {
		return new AppException(ErrorCode.INTERNAL, "O Google Meet não está disponível nesta instalação",
				HttpStatus.SERVICE_UNAVAILABLE, null);
	}
}
