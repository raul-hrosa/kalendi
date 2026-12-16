package com.rhrosa.automation.common.tenant;

import java.io.IOException;
import java.util.UUID;

import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Define o tenant a partir do atributo de requisição "tenantId" (preenchido pelo filtro de autenticação,
 * fatia 2) e sempre limpa ao fim. Fica na cadeia de segurança, depois da autenticação.
 */
public class TenantContextFilter extends OncePerRequestFilter {

	public static final String ATTRIBUTE = "tenantId";

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (!(request.getAttribute(ATTRIBUTE) instanceof UUID tenantId)) {
			chain.doFilter(request, response);
			return;
		}
		try (TenantContext.Scope ignored = TenantContext.open(tenantId)) {
			chain.doFilter(request, response);
		}
	}
}
