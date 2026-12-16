package com.rhrosa.automation.common.web;

import java.io.ByteArrayInputStream;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;

/** ServletInputStream sobre bytes já lidos (síncrono, sempre pronto). */
class ByteArrayServletInputStream extends ServletInputStream {

	private final ByteArrayInputStream in;

	ByteArrayServletInputStream(byte[] bytes) {
		this.in = new ByteArrayInputStream(bytes);
	}

	@Override
	public int read() {
		return in.read();
	}

	@Override
	public boolean isFinished() {
		return in.available() == 0;
	}

	@Override
	public boolean isReady() {
		return true;
	}

	@Override
	public void setReadListener(ReadListener listener) {
		throw new UnsupportedOperationException("Leitura assíncrona não suportada");
	}
}
