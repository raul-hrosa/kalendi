package com.rhrosa.automation.signup;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.IssuedSession;
import com.rhrosa.automation.auth.SessionCookie;
import com.rhrosa.automation.auth.SessionResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@Tag(name = "auth")
@RestController
@RequestMapping("/api/v1/auth")
class SignupController {

	private final SignupService signup;
	private final SessionCookie cookie;
	private final SignupGate gate;

	SignupController(SignupService signup, SessionCookie cookie, SignupGate gate) {
		this.signup = signup;
		this.cookie = cookie;
		this.gate = gate;
	}

	@Operation(summary = "Diz se o cadastro está aberto (o piloto é só por convite)")
	@GetMapping("/signup-status")
	Map<String, Boolean> signupStatus() {
		return Map.of("enabled", gate.isOpen());
	}

	@Operation(summary = "Cadastro self-service do psicólogo",
			description = "Cria usuário, empresa (tipo Psicólogo) e vínculo ADMIN, abre a sessão (cookie) e envia o e-mail "
					+ "de verificação. E-mail ou endereço já usados: 409. Limite de 5 cadastros por IP por hora.")
	@PostMapping("/signup")
	@ResponseStatus(HttpStatus.CREATED)
	SessionResponse signup(@Valid @RequestBody SignupRequest body, HttpServletRequest request,
			HttpServletResponse response) {
		if (!gate.isOpen()) {
			throw new com.rhrosa.automation.common.error.AppException(com.rhrosa.automation.common.error.ErrorCode.FORBIDDEN,
					"O cadastro é feito por convite.", HttpStatus.FORBIDDEN, null);
		}
		IssuedSession issued = signup.signup(body, request.getRemoteAddr());
		cookie.write(response, issued.token(), Duration.between(Instant.now(), issued.expiresAt()));
		return issued.session();
	}

	@Operation(summary = "Confirma o e-mail pelo link recebido",
			description = "Token de uso único e 24 h. Já usado: 410 INVITE_USED; vencido: 410 INVITE_EXPIRED.")
	@PostMapping("/verify-email")
	Map<String, Boolean> verifyEmail(@Valid @RequestBody VerifyEmailRequest body) {
		return signup.verifyEmail(body.token());
	}
}
