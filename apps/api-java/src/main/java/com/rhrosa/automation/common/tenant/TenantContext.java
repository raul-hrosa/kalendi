package com.rhrosa.automation.common.tenant;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Tenant da execução atual. Em requisições autenticadas quem define é o TenantContextFilter; em
 * canais (webhook, simulador) e tarefas em segundo plano, use runAs. Funciona com threads virtuais.
 */
public final class TenantContext {

	private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

	private TenantContext() {
	}

	public static Optional<UUID> current() {
		return Optional.ofNullable(CURRENT.get());
	}

	/** Define o tenant até o close(); restaura o anterior (ou limpa) ao fechar. */
	public static Scope open(UUID tenantId) {
		UUID previous = CURRENT.get();
		CURRENT.set(tenantId);
		return () -> {
			if (previous == null) {
				CURRENT.remove();
			}
			else {
				CURRENT.set(previous);
			}
		};
	}

	public static <T> T runAs(UUID tenantId, Supplier<T> fn) {
		try (Scope ignored = open(tenantId)) {
			return fn.get();
		}
	}

	public static void runAs(UUID tenantId, Runnable fn) {
		runAs(tenantId, () -> {
			fn.run();
			return null;
		});
	}

	/** AutoCloseable sem exceção verificada. */
	@FunctionalInterface
	public interface Scope extends AutoCloseable {
		@Override
		void close();
	}
}
