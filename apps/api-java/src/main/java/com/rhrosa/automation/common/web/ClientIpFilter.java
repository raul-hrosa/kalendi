package com.rhrosa.automation.common.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.rhrosa.automation.config.AppProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * O IP do cliente atrás de proxies (TRUST_PROXY_HOPS, como o "trust proxy" do Express). Com 0 saltos o cabeçalho
 * X-Forwarded-For é ignorado, então ninguém forja o IP dos limites de taxa. Com N saltos vale o endereço N posições
 * da direita para a esquerda na cadeia (X-Forwarded-For mais o endereço do socket): o que o cliente mandou fica à
 * esquerda e nunca ganha. O resto da API continua lendo {@code getRemoteAddr()}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ClientIpFilter extends OncePerRequestFilter {

	/** IPv4 ou IPv6 e nada mais: o valor vira chave de limite de taxa e vai para o log e a auditoria. */
	private static final Pattern ADDRESS = Pattern.compile("^[0-9A-Fa-f:.]{2,45}$");

	private final int hops;

	@Autowired
	public ClientIpFilter(AppProperties props) {
		this(props.trustProxyHops());
	}

	ClientIpFilter(int hops) {
		this.hops = hops;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return hops == 0;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String ip = clientIp(request);
		chain.doFilter(ip.equals(request.getRemoteAddr()) ? request : new HttpServletRequestWrapper(request) {
			@Override
			public String getRemoteAddr() {
				return ip;
			}
		}, response);
	}

	private String clientIp(HttpServletRequest request) {
		String socket = request.getRemoteAddr();
		List<String> chain = new ArrayList<>();
		for (String header : Collections.list(request.getHeaders("X-Forwarded-For"))) {
			for (String part : header.split(",", -1)) {
				chain.add(part.strip());
			}
		}
		if (chain.isEmpty()) {
			return socket;
		}
		chain.add(socket);
		String picked = chain.get(Math.max(0, chain.size() - 1 - hops));
		return ADDRESS.matcher(picked).matches() ? picked : socket;
	}
}
