package com.rhrosa.automation.auth;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@Tag(name = "auth")
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

	private final AuthService auth;
	private final SessionCookie cookie;

	AuthController(AuthService auth, SessionCookie cookie) {
		this.auth = auth;
		this.cookie = cookie;
	}

	@Operation(summary = "Entra no painel",
			description = "Grava o JWT no cookie httpOnly `rhrosa_session` (12h). Com um único vínculo, já entra na "
					+ "empresa; com vários, `activeTenant` vem nulo e o frontend chama /auth/switch-tenant. "
					+ "E-mail ou senha errados: 401 com mensagem genérica. Empresa suspensa: 403 TENANT_SUSPENDED.")
	@PostMapping("/login")
	SessionResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
			HttpServletResponse response) {
		return open(auth.login(body.email(), body.password(), request.getRemoteAddr()), response);
	}

	@Operation(summary = "Sai do painel (remove o cookie e invalida as sessões já emitidas)")
	@PostMapping("/logout")
	Map<String, Boolean> logout(HttpServletRequest request, HttpServletResponse response) {
		auth.logout(SessionCookie.read(request));
		cookie.clear(response);
		return Map.of("ok", true);
	}

	@Operation(summary = "Sessão atual",
			description = "Usuário, empresa ativa, vínculos e platform_role. Não exige empresa ativa.")
	@GetMapping("/me")
	SessionResponse me(@AuthenticationPrincipal AuthInfo me) {
		return auth.session(me.userId(), me.tenantId(), me.expiresAt(), me.support());
	}

	@Operation(summary = "Troca a empresa ativa",
			description = "Emite um token novo (cookie) se o usuário tiver vínculo com a empresa.")
	@PostMapping("/switch-tenant")
	SessionResponse switchTenant(@Valid @RequestBody SwitchTenantRequest body, @AuthenticationPrincipal AuthInfo me,
			HttpServletRequest request, HttpServletResponse response) {
		return open(auth.switchTenant(me.userId(), body.tenantId(), me.tenantId(), request.getRemoteAddr()),
				response);
	}

	@Operation(summary = "Encerra a sessão de suporte",
			description = "Só em sessões de suporte (spec 16.4): registra na auditoria e troca o cookie por uma "
					+ "sessão normal do operador, sem empresa.")
	@PostMapping("/support-session/end")
	SessionResponse endSupport(@AuthenticationPrincipal AuthInfo me, HttpServletRequest request,
			HttpServletResponse response) {
		if (me.support() == null || me.tenantId() == null) {
			throw new AppException(ErrorCode.FORBIDDEN, "Esta sessão não é de suporte", HttpStatus.FORBIDDEN, null);
		}
		return open(auth.endSupport(me.userId(), me.tenantId(), request.getRemoteAddr()), response);
	}

	private SessionResponse open(IssuedSession issued, HttpServletResponse response) {
		cookie.write(response, issued.token(), java.time.Duration.between(java.time.Instant.now(), issued.expiresAt()));
		return issued.session();
	}
}
