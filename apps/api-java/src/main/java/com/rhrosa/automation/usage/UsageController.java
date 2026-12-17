package com.rhrosa.automation.usage;

import java.util.regex.Pattern;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.error.FieldErrors;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "usage")
@RestController
@RequestMapping("/api/v1/usage")
class UsageController {

	private static final Pattern MONTH = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

	private final UsageService usage;

	UsageController(UsageService usage) {
		this.usage = usage;
	}

	@Operation(summary = "Consumo de mensagens do mês e franquia do plano",
			description = "period no formato YYYY-MM; padrão: mês atual no fuso da empresa.")
	@GetMapping
	UsageView get(@RequestParam(required = false) String period) {
		if (period != null && !MONTH.matcher(period).matches()) {
			throw new FieldErrors().add("period", "Use o formato YYYY-MM").throwNow();
		}
		return usage.usage(period);
	}
}
