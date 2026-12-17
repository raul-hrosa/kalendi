package com.rhrosa.automation.invites;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/** Links públicos de convite e de redefinição de senha (spec 7.1). */
@Tag(name = "auth")
@RestController
@RequestMapping("/api/v1/auth/invites")
class InvitesController {

	private final InvitesService invites;

	InvitesController(InvitesService invites) {
		this.invites = invites;
	}

	@Operation(summary = "Dados públicos do convite",
			description = "Empresa, e-mail e propósito (convite ou redefinição). 404 para link inválido; 410 INVITE_USED "
					+ "ou INVITE_EXPIRED quando já foi usado ou venceu.")
	@GetMapping("/{token}")
	PublicInvite describe(@PathVariable String token) {
		return invites.describe(token);
	}

	@Operation(summary = "Aceita o convite",
			description = "Cria ou completa o usuário e o vínculo (convite) ou grava a senha nova (redefinição). Uso único. "
					+ "Quem já tem conta confirma com a senha atual. Depois, o usuário entra por /login.")
	@PostMapping("/{token}/accept")
	AcceptInviteResponse accept(@PathVariable String token, @Valid @RequestBody AcceptInviteRequest body,
			HttpServletRequest request) {
		return invites.accept(token, body, request.getRemoteAddr());
	}
}
