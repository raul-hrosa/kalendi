package com.rhrosa.automation.billing;

import java.io.IOException;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.ApiErrorWriter;
import com.rhrosa.automation.common.error.ErrorCode;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Modo somente leitura: depois da autenticação, nega gravações de empresas com assinatura vencida (403
 * SUBSCRIPTION_REQUIRED). Empresas sem assinatura (criadas pelo console) e sessões de suporte não são afetadas.
 */
public class SubscriptionFilter extends OncePerRequestFilter {

	static final String MESSAGE = "Sua assinatura está vencida. Você pode consultar seus dados, mas só volta a alterar "
			+ "depois do pagamento.";

	private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");
	/** Caminhos que continuam livres para quem está com a assinatura vencida: pagar e entrar/sair. */
	private static final String[] FREE_PREFIXES = { "/api/v1/billing", "/api/v1/auth" };

	private final SubscriptionRepository subscriptions;
	private final ApiErrorWriter writer;

	public SubscriptionFilter(SubscriptionRepository subscriptions, ApiErrorWriter writer) {
		this.subscriptions = subscriptions;
		this.writer = writer;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		if (READ_METHODS.contains(request.getMethod())) {
			return true;
		}
		String path = request.getRequestURI();
		for (String prefix : FREE_PREFIXES) {
			if (path.equals(prefix) || path.startsWith(prefix + "/")) {
				return true;
			}
		}
		return false;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof AuthInfo auth && auth.tenantId() != null
				&& auth.support() == null && subscriptions.findById(auth.tenantId()).filter(s -> s.readOnly(java.time.Instant.now())).isPresent()) {
			writer.write(response, HttpStatus.FORBIDDEN, ErrorCode.SUBSCRIPTION_REQUIRED, MESSAGE);
			return;
		}
		chain.doFilter(request, response);
	}
}
