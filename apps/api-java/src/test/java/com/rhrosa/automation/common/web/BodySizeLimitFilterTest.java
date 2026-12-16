package com.rhrosa.automation.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.rhrosa.automation.common.error.ApiErrorWriter;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import tools.jackson.databind.json.JsonMapper;

/** Corpo sem Content-Length (chunked): o filtro corta no limite sem ler tudo. */
class BodySizeLimitFilterTest {

	private final BodySizeLimitFilter filter = new BodySizeLimitFilter(new ApiErrorWriter(JsonMapper.builder().build()));

	/** Requisição "chunked": sem Content-Length, com fluxo que conta os bytes lidos. */
	private static HttpServletRequest chunked(int size, AtomicLong bytesRead) {
		var delegate = new MockHttpServletRequest("POST", "/api/v1/x");
		return new HttpServletRequestWrapper(delegate) {
			final ByteArrayInputStream data = new ByteArrayInputStream(new byte[size]);

			@Override
			public long getContentLengthLong() {
				return -1;
			}

			@Override
			public int getContentLength() {
				return -1;
			}

			@Override
			public ServletInputStream getInputStream() {
				return new ServletInputStream() {
					@Override
					public int read() {
						int b = data.read();
						if (b >= 0) {
							bytesRead.incrementAndGet();
						}
						return b;
					}

					@Override
					public boolean isFinished() {
						return data.available() == 0;
					}

					@Override
					public boolean isReady() {
						return true;
					}

					@Override
					public void setReadListener(ReadListener listener) {
					}
				};
			}
		};
	}

	@Test
	void chunkedBodyOver100KbIs413WithoutReadingAll() throws Exception {
		var read = new AtomicLong();
		var response = new MockHttpServletResponse();
		var chain = new org.springframework.mock.web.MockFilterChain();

		filter.doFilter(chunked(500_000, read), response, chain);

		assertThat(response.getStatus()).isEqualTo(413);
		assertThat(response.getContentAsString()).contains("\"code\":\"VALIDATION_FAILED\"");
		assertThat(chain.getRequest()).isNull();
		assertThat(read.get()).isLessThanOrEqualTo(100 * 1024 + 1L);
	}

	@Test
	void chunkedBodyUnderLimitIsReplayedToTheChain() throws Exception {
		var response = new MockHttpServletResponse();
		var chain = new org.springframework.mock.web.MockFilterChain();

		filter.doFilter(chunked(50_000, new AtomicLong()), response, chain);

		assertThat(response.getStatus()).isEqualTo(200);
		var forwarded = (HttpServletRequest) chain.getRequest();
		assertThat(forwarded).isNotNull();
		try {
			assertThat(forwarded.getInputStream().readAllBytes()).hasSize(50_000);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}
}
