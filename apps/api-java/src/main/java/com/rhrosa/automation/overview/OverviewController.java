package com.rhrosa.automation.overview;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "overview")
@RestController
@RequestMapping("/api/v1/overview")
class OverviewController {

	private final OverviewService overview;

	OverviewController(OverviewService overview) {
		this.overview = overview;
	}

	@Operation(summary = "Visão geral do psicólogo: indicadores, gráfico semanal, hoje, próximas e financeiro")
	@GetMapping
	OverviewView get() {
		return overview.overview();
	}
}
