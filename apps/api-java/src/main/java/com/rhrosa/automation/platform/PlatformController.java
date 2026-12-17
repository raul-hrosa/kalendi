package com.rhrosa.automation.platform;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.auth.AuthService;
import com.rhrosa.automation.auth.SessionCookie;
import com.rhrosa.automation.auth.TokenService;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.common.web.QueryParams;
import com.rhrosa.automation.invites.InviteLink;
import com.rhrosa.automation.settings.SettingsService;
import com.rhrosa.automation.settings.SettingsView;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

/**
 * Console de operação da RHROSA (spec 7.9 e 16). Todas as rotas exigem platform_role ADMIN (o filtro de
 * autenticação barra os demais) e recebem o id da empresa na URL; toda escrita gera auditoria.
 */
@Tag(name = "platform")
@RestController
@RequestMapping("/api/v1/platform")
class PlatformController {

	private static final int AUDIT_DEFAULT_LIMIT = 50;
	private static final int AUDIT_MAX_LIMIT = 100;

	private static final java.util.regex.Pattern MONTH = java.util.regex.Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

	private final PlatformOverviewService overviewService;
	private final PlatformCreateService createService;
	private final PlatformPlanService planService;
	private final SettingsService settings;
	private final PlatformTenantsService tenantsService;
	private final PlatformConfigService config;
	private final PlatformMembersService members;
	private final PlatformAuditService audit;
	private final AuthService auth;
	private final SessionCookie cookie;

	PlatformController(PlatformOverviewService overviewService, PlatformCreateService createService,
			PlatformPlanService planService, SettingsService settings, PlatformTenantsService tenantsService, PlatformConfigService config,
			PlatformMembersService members, PlatformAuditService audit, AuthService auth, SessionCookie cookie) {
		this.overviewService = overviewService;
		this.createService = createService;
		this.planService = planService;
		this.settings = settings;
		this.tenantsService = tenantsService;
		this.config = config;
		this.members = members;
		this.audit = audit;
		this.auth = auth;
		this.cookie = cookie;
	}

	private static Actor actor(AuthInfo me, HttpServletRequest request) {
		return new Actor(me.userId(), request.getRemoteAddr());
	}

	@Operation(summary = "Visão geral da plataforma",
			description = "Totais (empresas por status, conversas, mensagens e agendamentos), empresas que precisam de "
					+ "atenção e mensagens do bot por conversa em cada empresa (spec 5.9).")
	@GetMapping("/overview")
	Map<String, Object> overview() {
		return overviewService.overview(java.time.Instant.now());
	}

	@Operation(summary = "Cria a empresa a partir de um modelo de ramo",
			description = "Usa o modelo (serviços, horários, vocabulário, FAQ, módulos, canal do simulador), com os "
					+ "ajustes de `template`. Com `firstAdmin`, já devolve o link de convite. Slug em uso: 409.")
	@PostMapping("/tenants")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, Object> create(@RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo me,
			HttpServletRequest request) {
		return createService.create(PlatformInputs.createTenant(body), actor(me, request));
	}

	@Operation(summary = "Configurações da empresa")
	@GetMapping("/tenants/{id}/settings")
	SettingsView settings(@PathVariable String id) {
		UUID tenantId = IdPath.parse(id);
		tenantsService.detailExists(tenantId);
		return settings.getFor(tenantId);
	}

	@Operation(summary = "Edita as configurações, incluindo vocabulário e simulador",
			description = "`simulatorAccessCode`: texto define o código (Argon2); `null` remove.")
	@PatchMapping("/tenants/{id}/settings")
	SettingsView updateSettings(@PathVariable String id, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		UUID tenantId = IdPath.parse(id);
		tenantsService.detailExists(tenantId);
		return settings.updateFromConsole(tenantId, body, me.userId(), request.getRemoteAddr());
	}

	@Operation(summary = "Plano, preços e franquia (spec 3.19)")
	@PatchMapping("/tenants/{id}/plan")
	Map<String, Object> updatePlan(@PathVariable String id, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		UUID tenantId = IdPath.parse(id);
		return planService.update(tenantId, PlatformInputs.planChange(body), actor(me, request));
	}

	@Operation(summary = "Consumo do mês, franquia, excedente e valor a faturar",
			description = "Padrão: mês atual no fuso da empresa.")
	@GetMapping("/tenants/{id}/usage")
	Map<String, Object> usage(@PathVariable String id, @RequestParam(required = false) String period) {
		if (period != null && !MONTH.matcher(period).matches()) {
			throw new FieldErrors().add("period", "Use o formato YYYY-MM").throwNow();
		}
		return planService.usage(IdPath.parse(id), period);
	}

	@Operation(summary = "Modelos de ramo (spec 16.5)")
	@GetMapping("/templates")
	Map<String, Object> templates() {
		return tenantsService.templates();
	}

	@Operation(summary = "Empresas, com métricas de uso",
			description = "Busca por nome ou slug. Sem `status`, as arquivadas ficam ocultas.")
	@GetMapping("/tenants")
	Map<String, Object> list(@RequestParam(required = false) String search,
			@RequestParam(required = false) String status) {
		FieldErrors errors = new FieldErrors();
		if (status != null && !List.of("ACTIVE", "SUSPENDED", "ARCHIVED", "ALL").contains(status)) {
			errors.add("status", "Use ACTIVE, SUSPENDED, ARCHIVED ou ALL");
		}
		if (search != null && search.trim().length() > 80) {
			errors.add("search", "Use no máximo 80 caracteres");
		}
		errors.throwIfAny();
		return tenantsService.list(search, status);
	}

	@Operation(summary = "Detalhes da empresa, métricas (30 dias) e canais")
	@GetMapping("/tenants/{id}")
	Map<String, Object> detail(@PathVariable String id) {
		return tenantsService.detail(IdPath.parse(id));
	}

	@Operation(summary = "Nome, slug, fuso e status",
			description = "Status: ACTIVE (reativar), SUSPENDED (suspender: bloqueia login e simulador) ou "
					+ "ARCHIVED (arquivar). `reason` vai para a auditoria.")
	@PatchMapping("/tenants/{id}")
	Map<String, Object> update(@PathVariable String id, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		return tenantsService.update(IdPath.parse(id), body, actor(me, request));
	}

	@Operation(summary = "Canais da empresa e estado do simulador")
	@GetMapping("/tenants/{id}/channels")
	Map<String, Object> channels(@PathVariable String id) {
		return config.channels(IdPath.parse(id));
	}

	@Operation(summary = "Liga ou desliga um canal")
	@PatchMapping("/tenants/{id}/channels/{channelId}")
	Map<String, Object> updateChannel(@PathVariable String id, @PathVariable String channelId,
			@RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		FieldErrors errors = new FieldErrors();
		PlatformInputs.rejectUnknown(body, java.util.Set.of("active"), errors);
		errors.throwIfAny();
		Boolean active = new JsonFields(body, errors).bool("active");
		errors.throwIfAny();
		return config.updateChannel(IdPath.parse(id), IdPath.parse(channelId), active, actor(me, request));
	}

	@Operation(summary = "Módulos e configuração")
	@GetMapping("/tenants/{id}/modules")
	Map<String, Object> modules(@PathVariable String id) {
		return config.modules(IdPath.parse(id));
	}

	@Operation(summary = "Liga, desliga, reordena ou configura um módulo")
	@PatchMapping("/tenants/{id}/modules/{key}")
	Map<String, Object> updateModule(@PathVariable String id, @PathVariable String key, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		ModuleKey module = java.util.Arrays.stream(ModuleKey.values()).filter(k -> k.key().equals(key)).findFirst()
				.orElseThrow(() -> IdPath.notFound("Módulo"));
		return config.updateModule(IdPath.parse(id), module, PlatformInputs.moduleChange(body), actor(me, request));
	}

	@Operation(summary = "Usuários e convites (pendentes primeiro)")
	@GetMapping("/tenants/{id}/members")
	Map<String, Object> listMembers(@PathVariable String id) {
		return members.list(IdPath.parse(id));
	}

	@Operation(summary = "Gera um link de convite (7 dias)", description = "Sem e-mail: o console mostra o link para copiar.")
	@PostMapping("/tenants/{id}/invites")
	@ResponseStatus(HttpStatus.CREATED)
	InviteLink invite(@PathVariable String id, @Valid @RequestBody CreateInviteRequest body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		return members.invite(IdPath.parse(id), body.email(), body.role(), actor(me, request));
	}

	@Operation(summary = "Revoga um convite ou link de redefinição pendente")
	@DeleteMapping("/tenants/{id}/invites/{inviteId}")
	Map<String, Boolean> revokeInvite(@PathVariable String id, @PathVariable String inviteId,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		members.revokeInvite(IdPath.parse(id), IdPath.parse(inviteId), actor(me, request));
		return Map.of("ok", true);
	}

	@Operation(summary = "Remove o vínculo (efeito imediato)")
	@DeleteMapping("/tenants/{id}/members/{userId}")
	Map<String, Boolean> removeMember(@PathVariable String id, @PathVariable String userId,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		members.remove(IdPath.parse(id), IdPath.parse(userId), actor(me, request));
		return Map.of("ok", true);
	}

	@Operation(summary = "Gera link de redefinição de senha (1 hora)", description = "Para um usuário com vínculo nesta empresa.")
	@PostMapping("/tenants/{id}/members/{userId}/password-reset")
	@ResponseStatus(HttpStatus.CREATED)
	InviteLink passwordReset(@PathVariable String id, @PathVariable String userId,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request) {
		return members.passwordReset(IdPath.parse(id), IdPath.parse(userId), actor(me, request));
	}

	@Operation(summary = "Restaura os dados de demonstração",
			description = "Apaga contatos, conversas, mensagens e agendamentos e recria o histórico.")
	@PostMapping("/tenants/{id}/demo-reset")
	Map<String, Object> demoReset(@PathVariable String id, @AuthenticationPrincipal AuthInfo me,
			HttpServletRequest request) {
		return tenantsService.demoReset(IdPath.parse(id), actor(me, request));
	}

	@Operation(summary = "Abre o painel da empresa em modo suporte (spec 16.4)",
			description = "Motivo obrigatório. Troca o cookie por um token do painel da empresa válido por 60 minutos; "
					+ "toda ação nele sai na auditoria com via_support_session. Sair: POST /auth/support-session/end.")
	@PostMapping("/tenants/{id}/support-session")
	Map<String, Object> supportSession(@PathVariable String id, @Valid @RequestBody SupportSessionRequest body,
			@AuthenticationPrincipal AuthInfo me, HttpServletRequest request, HttpServletResponse response) {
		UUID tenantId = IdPath.parse(id);
		var issued = auth.startSupport(me.userId(), tenantId, body.reason(), request.getRemoteAddr());
		cookie.write(response, issued.token(), TokenService.SUPPORT_TTL);
		Map<String, Object> out = new java.util.LinkedHashMap<>();
		out.put("ok", true);
		out.put("tenantId", tenantId);
		out.put("expiresAt", com.rhrosa.automation.common.time.Iso.format(issued.expiresAt()));
		out.put("redirectTo", "/painel");
		return out;
	}

	@Operation(summary = "Trilha de auditoria",
			description = "Filtros: empresa, autor (id, e-mail ou nome), ação (exata ou prefixo, ex.: `tenant.`) e "
					+ "período. Mais recentes primeiro; `nextCursor` nulo na última página.")
	@GetMapping("/audit")
	Map<String, Object> audit(@RequestParam(required = false) String tenantId,
			@RequestParam(required = false) String actor, @RequestParam(required = false) String action,
			@RequestParam(required = false) String from, @RequestParam(required = false) String to,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) String limit) {
		FieldErrors errors = new FieldErrors();
		UUID tenant = QueryParams.optionalUuid("tenantId", tenantId, errors);
		UUID cursorId = QueryParams.optionalUuid("cursor", cursor, errors);
		Instant start = instant("from", from, errors);
		Instant end = instant("to", to, errors);
		int size = limit(limit, errors);
		errors.throwIfAny();
		return audit.page(new PlatformAuditService.Query(tenant, actor, action, start, end, cursorId, size));
	}

	private static Instant instant(String path, String value, FieldErrors errors) {
		try {
			return value == null ? null : Instant.parse(value);
		}
		catch (DateTimeParseException e) {
			errors.add(path, "Use data e hora no formato ISO 8601");
			return null;
		}
	}

	private static int limit(String value, FieldErrors errors) {
		if (value == null) {
			return AUDIT_DEFAULT_LIMIT;
		}
		try {
			int n = Integer.parseInt(value.trim());
			if (n >= 1 && n <= AUDIT_MAX_LIMIT) {
				return n;
			}
		}
		catch (NumberFormatException e) {
			// cai no erro abaixo
		}
		errors.add("limit", "Use um número de 1 a " + AUDIT_MAX_LIMIT);
		return AUDIT_DEFAULT_LIMIT;
	}
}
