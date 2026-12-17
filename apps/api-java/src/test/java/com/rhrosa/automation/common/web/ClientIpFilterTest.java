package com.rhrosa.automation.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ClientIpFilterTest {

	private static final String PROXY = "10.0.0.1";

	/** O IP que o resto da aplicação enxerga (getRemoteAddr) para uma cadeia de proxies. */
	private static String seen(int hops, String remote, String... forwarded) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr(remote);
		for (String value : forwarded) {
			request.addHeader("X-Forwarded-For", value);
		}
		AtomicReference<String> ip = new AtomicReference<>();
		new ClientIpFilter(hops).doFilter(request, new MockHttpServletResponse(),
				new MockFilterChain(new jakarta.servlet.http.HttpServlet() {
					@Override
					protected void service(jakarta.servlet.http.HttpServletRequest req,
							jakarta.servlet.http.HttpServletResponse res) {
						ip.set(req.getRemoteAddr());
					}
				}));
		return ip.get();
	}

	@Test
	void withoutProxiesTheHeaderIsIgnoredSoItCannotBeForged() throws Exception {
		assertThat(seen(0, "198.51.100.20", "1.2.3.4")).isEqualTo("198.51.100.20");
	}

	@Test
	void behindOneProxyTheClientIsTheLastAddressItForwarded() throws Exception {
		assertThat(seen(1, PROXY, "203.0.113.9")).isEqualTo("203.0.113.9");
	}

	@Test
	void anAddressForgedByTheClientNeverWins() throws Exception {
		// o cliente mandou "1.1.1.1"; o proxy acrescentou o endereço real à direita
		assertThat(seen(1, PROXY, "1.1.1.1, 203.0.113.9")).isEqualTo("203.0.113.9");
	}

	@Test
	void behindTwoProxiesItSkipsTheSecondOne() throws Exception {
		assertThat(seen(2, PROXY, "198.51.100.7, 10.1.1.1")).isEqualTo("198.51.100.7");
	}

	@Test
	void moreHopsThanTheChainFallsBackToTheFirstAddress() throws Exception {
		assertThat(seen(5, PROXY, "198.51.100.7")).isEqualTo("198.51.100.7");
	}

	@Test
	void withoutTheHeaderItKeepsTheSocketAddress() throws Exception {
		assertThat(seen(1, "198.51.100.20")).isEqualTo("198.51.100.20");
	}

	@Test
	void severalHeaderLinesAreOneChain() throws Exception {
		assertThat(seen(1, PROXY, "1.1.1.1", "203.0.113.9")).isEqualTo("203.0.113.9");
	}

	@Test
	void ipv6Works() throws Exception {
		assertThat(seen(1, PROXY, "2001:db8::7")).isEqualTo("2001:db8::7");
	}

	@Test
	void aGarbageValueFallsBackToTheSocketAddressInsteadOfBecomingAKey() throws Exception {
		assertThat(seen(1, PROXY, "<script>alert(1)</script>")).isEqualTo(PROXY);
		assertThat(seen(1, PROXY, "x".repeat(300))).isEqualTo(PROXY);
		assertThat(seen(1, PROXY, "203.0.113.9, ")).isEqualTo(PROXY);
	}
}
