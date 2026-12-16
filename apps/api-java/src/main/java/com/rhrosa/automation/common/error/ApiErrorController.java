package com.rhrosa.automation.common.error;

import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Destino do "error dispatch" do container: erros que escapam do MVC (caminho rejeitado pelo firewall,
 * falha em filtro) saem no formato ApiError, e não no JSON padrão do Spring Boot.
 */
@Controller
class ApiErrorController implements ErrorController {

	@RequestMapping(path = "/error", produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<ApiError> error(HttpServletRequest request) {
		HttpStatus status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) instanceof Integer code
				&& HttpStatus.resolve(code) != null ? HttpStatus.valueOf(code) : HttpStatus.INTERNAL_SERVER_ERROR;
		return ResponseEntity.status(status)
				.body(ApiError.of(HttpStatusErrors.codeFor(status), HttpStatusErrors.messageFor(status), null));
	}
}
