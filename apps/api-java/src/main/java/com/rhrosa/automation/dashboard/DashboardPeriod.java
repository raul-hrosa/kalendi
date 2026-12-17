package com.rhrosa.automation.dashboard;

import java.time.Duration;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonValue;

/** Período das métricas: últimos 7, 30 ou 90 dias até agora. */
public enum DashboardPeriod {
	DAYS_7("7d", 7), DAYS_30("30d", 30), DAYS_90("90d", 90);

	private final String value;
	private final int days;

	DashboardPeriod(String value, int days) {
		this.value = value;
		this.days = days;
	}

	@JsonValue
	public String value() {
		return value;
	}

	Instant from(Instant now) {
		return now.minus(Duration.ofDays(days));
	}

	/** Valor da consulta ({@code 7d}, {@code 30d}, {@code 90d}) ou {@code null} se não for um deles. */
	static DashboardPeriod parse(String text) {
		for (DashboardPeriod period : values()) {
			if (period.value.equals(text)) {
				return period;
			}
		}
		return null;
	}
}
