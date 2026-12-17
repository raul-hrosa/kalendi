package com.rhrosa.automation.demo;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Restaura o histórico de demonstração (spec 7.7 e 10). Só para as empresas listadas em DEMO_TENANT_SLUGS: numa
 * empresa real, o botão apagaria os dados do cliente.
 */
@Tag(name = "demo")
@RestController
@RequestMapping("/api/v1/demo")
class DemoController {

	private final DemoData demo;
	private final AuditService audit;

	DemoController(DemoData demo, AuditService audit) {
		this.demo = demo;
		this.audit = audit;
	}

	@Operation(summary = "Restaura os dados de demonstração da empresa ativa")
	@PostMapping("/reset")
	Map<String, Integer> reset(@AuthenticationPrincipal AuthInfo auth, HttpServletRequest request) {
		if (!demo.isDemoTenant(auth.tenantId())) {
			throw new AppException(ErrorCode.NOT_FOUND, "Recurso não encontrado", HttpStatus.NOT_FOUND, null);
		}
		if (auth.role() != MembershipRole.ADMIN) {
			throw new AppException(ErrorCode.FORBIDDEN, "Apenas administradores", HttpStatus.FORBIDDEN, null);
		}
		Map<String, Integer> counts = demo.reset(auth.tenantId()).counts();
		audit.record(AuditEntry.of("demo.reset", auth.userId(), auth.tenantId(), request.getRemoteAddr())
				.withMetadata(new java.util.LinkedHashMap<String, Object>(counts)));
		return counts;
	}
}
