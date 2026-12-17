package com.rhrosa.automation.appointments;

import java.sql.SQLException;
import java.util.regex.Pattern;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

import org.springframework.http.HttpStatus;

/**
 * Falhas que, ao gravar uma sessão, significam "outro pedido ficou com o horário": a violação da proteção contra
 * horário duplicado (exclusion constraint) e o deadlock que o Postgres pode devolver quando duas gravações disputam
 * o mesmo horário ao mesmo tempo.
 */
public final class SlotConflicts {

	private static final Pattern MESSAGE = Pattern
			.compile("23P01|exclusion constraint|appointments_no_overlap|40P01|deadlock|write conflict",
					Pattern.CASE_INSENSITIVE);

	private SlotConflicts() {
	}

	public static boolean isConflict(Throwable error) {
		for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
			if (t instanceof SQLException sql && ("23P01".equals(sql.getSQLState()) || "40P01".equals(sql.getSQLState()))) {
				return true;
			}
			if (t.getMessage() != null && MESSAGE.matcher(t.getMessage()).find()) {
				return true;
			}
		}
		return false;
	}

	public static AppException unavailable() {
		return new AppException(ErrorCode.SLOT_UNAVAILABLE, "Esse horário não está mais disponível",
				HttpStatus.CONFLICT, null);
	}
}
