package com.rhrosa.automation.health;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/v1/health")
class HealthController {

	record Status(String status, String database) {
	}

	private final HealthService service;

	HealthController(HealthService service) {
		this.service = service;
	}

	@GetMapping
	Status check() {
		return service.check();
	}
}
