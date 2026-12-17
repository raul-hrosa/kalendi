package com.rhrosa.automation.usage;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

class UsageMeterTest {

	@Test
	void freeAllowanceOf1000AndThirtyFiveTenthsOfACentRoundedOnTheTotal() {
		assertThat(UsageMeter.estimateCostCents(BillableCategory.SERVICE, 1000)).isZero();
		assertThat(UsageMeter.estimateCostCents(BillableCategory.SERVICE, 1001)).isEqualTo(4);
		assertThat(UsageMeter.estimateCostCents(BillableCategory.SERVICE, 1002)).isEqualTo(7);
		assertThat(UsageMeter.estimateCostCents(BillableCategory.SERVICE, 2000)).isEqualTo(3500);
		assertThat(UsageMeter.estimateCostCents(BillableCategory.MARKETING, 10)).isEqualTo(320);
	}

	@Test
	void theMonthFollowsTheCompanyTimezone() {
		Instant at = Instant.parse("2027-01-01T01:30:00Z");
		assertThat(UsageMeter.period(at, ZoneId.of("America/Sao_Paulo"))).isEqualTo("2026-12");
		assertThat(UsageMeter.period(at, ZoneId.of("UTC"))).isEqualTo("2027-01");
	}
}
