package com.rhrosa.automation.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * Nome de pessoa (paciente, psicólogo): começa por letra e só leva letras (com acento), espaço, apóstrofo, ponto e
 * hífen, com pelo menos 2 letras. Recusa "asd123" e "@@". Nulo é válido (use {@code @NotNull} para exigir).
 * O nome de uma empresa pode ter números e não usa esta regra.
 */
@Documented
@Constraint(validatedBy = PersonNameValidator.class)
@Target({ ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT })
@Retention(RetentionPolicy.RUNTIME)
public @interface PersonName {

	String message() default "Use só letras, sem números ou símbolos";

	int max() default 80;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};
}
