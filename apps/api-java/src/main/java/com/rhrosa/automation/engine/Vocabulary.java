package com.rhrosa.automation.engine;

/** Termos do ramo usados nos textos do bot (ex.: paciente, especialidade, consulta). */
public record Vocabulary(String customer, String service, String services, String appointment) {
}
