package com.rhrosa.automation.partners;

import java.io.IOException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.rhrosa.automation.common.error.ApiErrorWriter;
import com.rhrosa.automation.common.error.ErrorCode;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Só o servidor da landing page entrega pedidos de parceria: exige o cabeçalho {@code X-Partner-Key}. Roda como
 * filtro, antes de ler o corpo, para que um chamador sem a chave nem chegue à validação e não gaste os limites.
 * O navegador de outros sites já é barrado pelo CORS e pela checagem de Origin.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 4)
public class PartnerKeyFilter extends OncePerRequestFilter {

	static final String PATH = "/api/v1/public/partner-applications";
	static final String HEADER = "X-Partner-Key";

	private final PartnerKeyGuard guard;
	private final ApiErrorWriter writer;

	PartnerKeyFilter(PartnerKeyGuard guard, ApiErrorWriter writer) {
		this.guard = guard;
		this.writer = writer;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !"POST".equals(request.getMethod()) || !PATH.equals(request.getRequestURI());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (guard.accepts(request.getHeader(HEADER))) {
			chain.doFilter(request, response);
			return;
		}
		writer.write(response, HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "Chave de acesso inválida");
	}
}
