package com.rhrosa.automation.common.web;

import java.io.IOException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.rhrosa.automation.config.AppProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Cabeçalhos de segurança. As respostas têm dado de paciente, então nada fica em cache. A documentação
 * (/api/docs) precisa de scripts e estilos próprios: fica sem a CSP fechada e sem no-store.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class SecurityHeadersFilter extends OncePerRequestFilter {

	/** A documentação (Swagger UI + OpenAPI) vive nestes caminhos. */
	static final String[] DOCS_PATTERNS = { "/api/docs", "/api/docs/**", "/api/swagger-ui/**", "/swagger-ui/**", "/webjars/**" };
	private static final String[] DOCS_PREFIXES = { "/api/docs", "/api/swagger-ui", "/swagger-ui", "/webjars" };

	private final boolean hsts;

	public SecurityHeadersFilter(AppProperties props) {
		this.hsts = props.production();
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		response.setHeader("X-Content-Type-Options", "nosniff");
		response.setHeader("X-Frame-Options", "DENY");
		response.setHeader("Referrer-Policy", "no-referrer");
		if (hsts) {
			response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
		}
		if (!isDocs(request.getRequestURI())) {
			response.setHeader("Cache-Control", "no-store");
			response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
		}
		chain.doFilter(request, response);
	}

	private static boolean isDocs(String uri) {
		for (String prefix : DOCS_PREFIXES) {
			if (uri.startsWith(prefix)) {
				return true;
			}
		}
		return false;
	}
}
