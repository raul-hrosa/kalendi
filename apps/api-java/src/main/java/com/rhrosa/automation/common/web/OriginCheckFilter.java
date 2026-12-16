package com.rhrosa.automation.common.web;

import java.io.IOException;
import java.util.Locale;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.rhrosa.automation.common.error.ApiErrorWriter;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.config.AppProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Defesa em profundidade contra requisição forjada entre sites (além de SameSite=Lax e do CORS): uma
 * mutação com Origin diferente do site é recusada. Sem Origin (chamadas de servidor, testes) passa, porque
 * navegadores sempre o enviam nas mutações entre origens. Webhooks se autenticam por assinatura/token.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 3)
public class OriginCheckFilter extends OncePerRequestFilter {

	private static final String[] EXEMPT_PREFIXES = { "/api/v1/channels/whatsapp/webhook", "/api/v1/billing/webhook" };

	private final String allowed;
	private final ApiErrorWriter writer;

	public OriginCheckFilter(AppProperties props, ApiErrorWriter writer) {
		this.allowed = normalize(props.webOrigin().toString());
		this.writer = writer;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String origin = request.getHeader("Origin");
		if (origin == null || !HttpMethods.WITH_BODY.contains(request.getMethod()) || isAllowedOrigin(origin)
				|| isExempt(request.getRequestURI())) {
			chain.doFilter(request, response);
			return;
		}
		writer.write(response, HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN, "Origem não permitida para esta operação");
	}

	/** Webhooks são chamados por servidores: ficam fora da verificação de origem e do CORS. */
	static boolean isExempt(String uri) {
		for (String prefix : EXEMPT_PREFIXES) {
			if (uri.startsWith(prefix)) {
				return true;
			}
		}
		return false;
	}

	/** Navegadores mandam o Origin já canônico: só normaliza quando a comparação direta falha. */
	private boolean isAllowedOrigin(String origin) {
		return origin.equals(allowed) || normalize(origin).equals(allowed);
	}

	static String normalize(String origin) {
		String value = origin.trim().toLowerCase(Locale.ROOT);
		while (value.endsWith("/")) {
			value = value.substring(0, value.length() - 1);
		}
		return value;
	}
}
