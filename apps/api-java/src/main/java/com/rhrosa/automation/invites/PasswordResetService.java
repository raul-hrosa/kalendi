package com.rhrosa.automation.invites;

import java.time.Duration;
import java.util.Comparator;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.rhrosa.automation.auth.Membership;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.ratelimit.KeyHash;
import com.rhrosa.automation.common.ratelimit.RateLimit;
import com.rhrosa.automation.common.ratelimit.RateLimiter;
import com.rhrosa.automation.mail.MailDispatcher;
import com.rhrosa.automation.mail.MailTemplates;
import com.rhrosa.automation.tenant.Tenant;

/**
 * Recuperação de senha pelo próprio usuário. O pedido nunca diz se o e-mail tem conta: o limite estourado também é
 * descartado em silêncio, e o trabalho (consulta e envio) corre depois da resposta, para o tempo de resposta não
 * revelar nada.
 */
@Service
public class PasswordResetService {

	private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

	/** Pedidos por hora, por IP e por e-mail. */
	static final RateLimit FORGOT_PER_IP = new RateLimit(5, Duration.ofHours(1));
	static final RateLimit FORGOT_PER_EMAIL = new RateLimit(3, Duration.ofHours(1));

	private final UserRepository users;
	private final MembershipRepository memberships;
	private final InvitesService invites;
	private final RateLimiter limiter;
	private final MailDispatcher dispatcher;

	PasswordResetService(UserRepository users, MembershipRepository memberships, InvitesService invites,
			RateLimiter limiter, MailDispatcher dispatcher) {
		this.users = users;
		this.memberships = memberships;
		this.invites = invites;
		this.limiter = limiter;
		this.dispatcher = dispatcher;
	}

	/** Volta na hora; o envio, se couber, acontece em segundo plano. */
	public void request(String email, String ip) {
		try {
			limiter.consume("forgot:ip:" + (ip == null ? "desconhecido" : ip), FORGOT_PER_IP);
			limiter.consume("forgot:email:" + KeyHash.sha256(email), FORGOT_PER_EMAIL);
		} catch (AppException overLimit) {
			log.debug("Pedido de redefinição acima do limite descartado");
			return;
		}
		dispatcher.runAsync("redefinição de senha", () -> send(email));
	}

	private void send(String email) {
		Optional<User> user = users.findByEmail(email).filter(u -> u.getPasswordHash() != null);
		if (user.isEmpty()) {
			return;
		}
		Optional<Membership> first = memberships.findAllByUser(user.get().getId()).stream()
				.filter(m -> m.getTenant().getStatus() == Tenant.Status.ACTIVE)
				.min(Comparator.comparing(Membership::getCreatedAt));
		if (first.isEmpty()) {
			return;
		}
		InviteLink link = invites.create(first.get().getTenant().getId(), user.get().getEmail(), first.get().getRole(),
				InvitePurpose.PASSWORD_RESET, user.get().getId());
		dispatcher.send(MailTemplates.passwordReset(user.get().getEmail(), link.url()));
	}
}
