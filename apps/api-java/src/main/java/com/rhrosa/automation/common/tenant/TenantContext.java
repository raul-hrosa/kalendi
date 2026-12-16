package com.rhrosa.automation.common.tenant;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.transaction.support.TransactionSynchronizationManager;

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

	/** O tenant da requisição; falha alto se não houver (rota de empresa sem tenant é um erro de programação). */
	public static UUID required() {
		return current().orElseThrow(() -> new IllegalStateException("Sem tenant no contexto"));
	}

	/** Define o tenant até o close(); restaura o anterior (ou limpa) ao fechar. */
	public static Scope open(UUID tenantId) {
		UUID previous = CURRENT.get();
		// O Hibernate fixa o tenant ao abrir a sessão (início da transação): trocar no meio leria e gravaria
		// no tenant antigo. Falhar alto é mais seguro do que vazar dados entre empresas.
		if (TransactionSynchronizationManager.isActualTransactionActive() && !Objects.equals(previous, tenantId)) {
			throw new IllegalStateException(
					"Não é possível mudar de tenant dentro de uma transação já aberta: abra o tenant antes da transação");
		}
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
