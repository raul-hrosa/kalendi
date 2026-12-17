package com.rhrosa.automation.series;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.web.IdPath;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "appointment-series")
@RestController
@RequestMapping("/api/v1/appointment-series")
class SeriesController {

	private final SeriesService series;

	SeriesController(SeriesService series) {
		this.series = series;
	}

	@Operation(summary = "Cria um atendimento recorrente semanal (uma sessão por data)",
			description = "Cada data vira uma sessão independente. Datas ocupadas, fora do expediente ou passadas "
					+ "são ignoradas e listadas em skipped.")
	@PostMapping
	SeriesResult create(@Valid @RequestBody CreateSeriesRequest body) {
		return series.create(body);
	}

	@Operation(summary = "Encerra o atendimento recorrente e cancela as sessões futuras confirmadas")
	@PostMapping("/{id}/end")
	SeriesResult.Ended end(@PathVariable String id) {
		return series.end(IdPath.parse(id));
	}
}
