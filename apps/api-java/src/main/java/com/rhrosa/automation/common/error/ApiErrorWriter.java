package com.rhrosa.automation.common.error;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/** Escreve um ApiError direto na resposta: usado por filtros, que ficam fora do @RestControllerAdvice. */
@Component
public class ApiErrorWriter {

	private final JsonMapper mapper;

	public ApiErrorWriter(JsonMapper mapper) {
		this.mapper = mapper;
	}

	public void write(HttpServletResponse response, HttpStatus status, ErrorCode code, String message)
			throws IOException {
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		mapper.writeValue(response.getOutputStream(), ApiError.of(code, message, null));
	}
}
