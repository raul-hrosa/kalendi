package com.rhrosa.automation.health;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

@Service
class HealthService {

	private final DatabaseProbe probe;

	HealthService(DatabaseProbe probe) {
		this.probe = probe;
	}

	HealthController.Status check() {
		try {
			probe.ping();
		}
		catch (RuntimeException e) {
			throw new AppException(ErrorCode.INTERNAL, "Banco indisponível", HttpStatus.SERVICE_UNAVAILABLE, null);
		}
		return new HealthController.Status("ok", "ok");
	}
}
