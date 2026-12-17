package com.rhrosa.automation.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SimulatorPhoneTest {

	@Test
	void addsBrazilsCodeToTenAndElevenDigitNumbers() {
		assertThat(SimulatorPhone.normalize("(11) 98888-7777")).isEqualTo("+5511988887777");
		assertThat(SimulatorPhone.normalize("1133334444")).isEqualTo("+551133334444");
	}

	@Test
	void keepsTheCountryCodeWhenThereIsAPlus() {
		assertThat(SimulatorPhone.normalize("+55 11 98888-7777")).isEqualTo("+5511988887777");
		assertThat(SimulatorPhone.normalize("+1 415 555 0100")).isEqualTo("+14155550100");
	}

	@Test
	void refusesWhatDoesNotLookLikeAPhone() {
		assertThat(SimulatorPhone.normalize("123")).isNull();
		assertThat(SimulatorPhone.normalize("abc")).isNull();
		assertThat(SimulatorPhone.normalize("+1234567890123456")).isNull();
	}

	@Test
	void theFictionalPhoneIsABrazilianMobileInSaoPaulo() {
		for (int i = 0; i < 50; i++) {
			assertThat(SimulatorPhone.random()).matches("^\\+55119\\d{8}$");
		}
	}
}
