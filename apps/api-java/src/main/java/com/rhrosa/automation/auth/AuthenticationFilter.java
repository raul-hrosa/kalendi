package com.rhrosa.automation.auth;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.rhrosa.automation.common.error.ApiErrorWriter;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.tenant.TenantContextFilter;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Autenticação do painel (spec 7.1). Toda rota exige o JWT, salvo as públicas ({@link RouteModes}). A cada
 * requisição revalida o usuário, o vínculo e o status da empresa (remover um vínculo ou suspender a empresa
 * tem efeito imediato) e deixa o {@link AuthInfo} como principal. O tenant do Hibernate sai daqui.
 */
public class AuthenticationFilter extends OncePerRequestFilter {

	private static final String UNAUTHORIZED = "Sessão expirada ou inválida. Entre novamente.";
	private static final String SUSPENDED = "Esta empresa está suspensa. Fale com a RHROSA.";

	private final TokenService tokens;
	private final UserRepository users;
	private final MembershipRepository memberships;
	private final TenantRepository tenants;
	private final ApiErrorWriter writer;
	private final java.util.function.Predicate<String> skip;

	public AuthenticationFilter(TokenService tokens, UserRepository users, MembershipRepository memberships,
			TenantRepository tenants, ApiErrorWriter writer, java.util.function.Predicate<String> skip) {
		this.tokens = tokens;
		this.users = users;
		this.memberships = memberships;
		this.tenants = tenants;
		this.writer = writer;
		this.skip = skip;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return skip.test(request.getRequestURI())
				|| RouteModes.of(request.getMethod(), request.getRequestURI()) == AuthMode.PUBLIC;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		// Já autenticado por um mecanismo anterior (nenhum em produção: a API é sem sessão; os testes de
		// segurança do Spring usam isto): não há o que revalidar.
		var existing = SecurityContextHolder.getContext().getAuthentication();
		if (existing != null && existing.isAuthenticated() && !(existing instanceof AnonymousAuthenticationToken)) {
			chain.doFilter(request, response);
			return;
		}
		AuthMode mode = RouteModes.of(request.getMethod(), request.getRequestURI());
		String token = SessionCookie.read(request);
		Optional<PanelClaims> claims = token == null ? Optional.empty() : tokens.verify(token);
		if (claims.isEmpty()) {
			deny(response, HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, UNAUTHORIZED);
			return;
		}
		Outcome outcome = authenticate(claims.get(), mode);
		if (outcome.error() != null) {
			deny(response, outcome.error().status(), outcome.error().code(), outcome.error().message());
			return;
		}
		AuthInfo info = outcome.info();
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken
				.authenticated(info, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
		if (info.tenantId() != null && mode == AuthMode.TENANT) {
			request.setAttribute(TenantContextFilter.ATTRIBUTE, info.tenantId());
		}
		MDC.put("user_id", info.userId().toString());
		if (info.tenantId() != null) {
			MDC.put("tenant_id", info.tenantId().toString());
		}
		try {
			chain.doFilter(request, response);
		} finally {
			MDC.remove("user_id");
			MDC.remove("tenant_id");
			SecurityContextHolder.clearContext();
		}
	}

	private record Failure(HttpStatus status, ErrorCode code, String message) {
	}

	private record Outcome(AuthInfo info, Failure error) {
		static Outcome ok(AuthInfo info) {
			return new Outcome(info, null);
		}

		static Outcome fail(HttpStatus status, ErrorCode code, String message) {
			return new Outcome(null, new Failure(status, code, message));
		}
	}

	private Outcome authenticate(PanelClaims claims, AuthMode mode) {
		User user = users.findById(claims.userId()).orElse(null);
		if (user == null || user.getPasswordHash() == null) {
			return Outcome.fail(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, UNAUTHORIZED);
		}
		// Sair e redefinir a senha avançam sessionsValidFrom: token emitido antes não vale mais. O iat tem
		// precisão de segundo, então um token do mesmo segundo da revogação ainda passa.
		Instant validFrom = user.getSessionsValidFrom();
		if (validFrom != null && claims.iat() < Math.floorDiv(validFrom.toEpochMilli(), 1000L)) {
			return Outcome.fail(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, UNAUTHORIZED);
		}
		Instant expires = Instant.ofEpochSecond(claims.exp());
		UUID tenantId = null;
		MembershipRole role = null;
		AuthInfo.SupportInfo support = null;

		if (mode == AuthMode.PLATFORM) {
			if (!user.isPlatformAdmin()) {
				return Outcome.fail(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN, "Acesso restrito à equipe RHROSA");
			}
		} else if (claims.support() != null && claims.tenantId() != null) {
			// Sessão de suporte (spec 16.4): o operador entra sem vínculo, só enquanto continuar ADMIN da
			// plataforma e a empresa estiver ativa.
			if (!user.isPlatformAdmin() || !claims.support().by().equals(user.getId())) {
				return Outcome.fail(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, UNAUTHORIZED);
			}
			Tenant tenant = tenants.findById(claims.tenantId()).orElse(null);
			if (tenant == null) {
				return Outcome.fail(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, UNAUTHORIZED);
			}
			if (mode == AuthMode.TENANT && tenant.getStatus() != Tenant.Status.ACTIVE) {
				return Outcome.fail(HttpStatus.FORBIDDEN, ErrorCode.TENANT_SUSPENDED, SUSPENDED);
			}
			tenantId = claims.tenantId();
			role = MembershipRole.ADMIN;
			support = new AuthInfo.SupportInfo(claims.support().reason());
		} else if (claims.tenantId() != null) {
			Membership membership = memberships.findByUserAndTenant(user.getId(), claims.tenantId()).orElse(null);
			if (mode == AuthMode.TENANT) {
				if (membership == null) {
					return Outcome.fail(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN,
							"Você não tem mais acesso a esta empresa");
				}
				if (membership.getTenant().getStatus() != Tenant.Status.ACTIVE) {
					return Outcome.fail(HttpStatus.FORBIDDEN, ErrorCode.TENANT_SUSPENDED, SUSPENDED);
				}
			}
			// Em rotas de sessão, um vínculo removido apenas deixa a sessão sem empresa ativa.
			if (membership != null) {
				tenantId = claims.tenantId();
				role = membership.getRole();
			}
		} else if (mode == AuthMode.TENANT) {
			return Outcome.fail(HttpStatus.FORBIDDEN, ErrorCode.TENANT_REQUIRED, "Escolha uma empresa para continuar");
		}
		return Outcome.ok(new AuthInfo(user.getId(), user.getName(), user.getEmail(), user.getPlatformRole(),
				tenantId, role, expires, support));
	}

	private void deny(HttpServletResponse response, HttpStatus status, ErrorCode code, String message)
			throws IOException {
		writer.write(response, status, code, message);
	}
}
