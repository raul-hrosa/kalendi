package com.rhrosa.automation.common.validation;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.rhrosa.automation.common.error.FieldErrors;

import tools.jackson.databind.JsonNode;

/** Valor em reais vindo do JSON: número de 0 a 99.999.999, com duas casas. {@code null} explícito apaga o valor. */
public final class PriceInput {

	public static final BigDecimal MAX = new BigDecimal("99999999");
	public static final String MESSAGE = "Valor inválido";

	private PriceInput() {
	}

	public static boolean valid(BigDecimal value) {
		return value != null && value.signum() >= 0 && value.compareTo(MAX) <= 0;
	}

	/** Devolve o valor, ou {@code null} se for {@code null} no JSON ou inválido (e então registra o erro do campo). */
	public static BigDecimal parse(JsonNode node, String field, FieldErrors errors) {
		if (node == null || node.isNull()) {
			return null;
		}
		if (!node.isNumber() || !valid(node.decimalValue())) {
			errors.add(field, MESSAGE);
			return null;
		}
		return node.decimalValue().setScale(2, RoundingMode.HALF_UP);
	}

	/** Igualdade por valor ({@code 120} e {@code 120.00} são o mesmo), com {@code null} igual a {@code null}. */
	public static boolean same(BigDecimal a, BigDecimal b) {
		return a == null ? b == null : b != null && a.compareTo(b) == 0;
	}
}
