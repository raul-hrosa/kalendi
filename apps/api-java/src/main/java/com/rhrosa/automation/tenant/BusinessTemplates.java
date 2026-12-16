package com.rhrosa.automation.tenant;

import java.util.List;
import java.util.Map;

import com.rhrosa.automation.engine.BusinessHours;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.engine.TimeRange;
import com.rhrosa.automation.engine.Vocabulary;
import com.rhrosa.automation.engine.Weekday;

/** Modelos de ramo, aplicados só na criação da empresa (spec 16.5). Espelham packages/contracts/src/templates.ts. */
public final class BusinessTemplates {

	public record Service(String name, String description, int durationMinutes, Double price) {
	}

	public record Faq(String title, String answer, List<String> keywords) {
	}

	public record Template(Tenant.BusinessType businessType, String label, Vocabulary vocabulary,
			BusinessHours businessHours, List<ModuleKey> modules, List<Service> services, List<Faq> faq,
			int slotIntervalMinutes) {
	}

	private static final List<TimeRange> CLOSED = List.of();

	private BusinessTemplates() {
	}

	private static BusinessHours week(List<TimeRange> weekday, List<TimeRange> saturday, List<TimeRange> monday) {
		return new BusinessHours(Map.of(Weekday.MON, monday, Weekday.TUE, weekday, Weekday.WED, weekday, Weekday.THU,
				weekday, Weekday.FRI, weekday, Weekday.SAT, saturday, Weekday.SUN, CLOSED));
	}

	public static Template of(Tenant.BusinessType type) {
		return switch (type) {
			case CLINIC -> {
				List<TimeRange> day = List.of(TimeRange.of("08:00", "12:00"), TimeRange.of("13:00", "18:00"));
				yield new Template(type, "Clínica", new Vocabulary("paciente", "especialidade", "especialidades", "consulta"),
						week(day, CLOSED, day), List.of(ModuleKey.SCHEDULING, ModuleKey.FAQ),
						List.of(new Service("Clínica geral", "Consulta de rotina", 30, null),
								new Service("Dermatologia", "Pele, cabelo e unhas", 40, null),
								new Service("Cardiologia", "Coração e circulação", 40, null)),
						List.of(new Faq("Endereço",
								"Estamos na Rua Exemplo, 123, sala 4. Há estacionamento conveniado em frente.",
								List.of("endereco", "onde fica", "localizacao", "como chegar")),
								new Faq("Formas de pagamento", "Aceitamos Pix, cartões de débito e crédito (até 3x) e dinheiro.",
										List.of("pagamento", "pix", "cartao", "parcela")),
								new Faq("Convênios",
										"Atendemos os convênios Saúde Mais e Vida Plena. Traga a carteirinha e um documento.",
										List.of("convenio", "plano de saude", "carteirinha"))),
						30);
			}
			case SALON -> {
				List<TimeRange> day = List.of(TimeRange.of("09:00", "19:00"));
				yield new Template(type, "Salão", new Vocabulary("cliente", "serviço", "serviços", "horário"),
						week(day, day, CLOSED), List.of(ModuleKey.SCHEDULING, ModuleKey.FAQ),
						List.of(new Service("Corte", null, 45, null), new Service("Escova", null, 40, null),
								new Service("Manicure", null, 50, null)),
						List.of(new Faq("Endereço", "Estamos na Avenida Exemplo, 456, loja 2.",
								List.of("endereco", "onde fica", "localizacao")),
								new Faq("Formas de pagamento", "Aceitamos Pix e cartões de débito e crédito.",
										List.of("pagamento", "pix", "cartao"))),
						30);
			}
			case PSYCHOLOGIST -> {
				List<TimeRange> day = List.of(TimeRange.of("08:00", "12:00"), TimeRange.of("14:00", "19:00"));
				yield new Template(type, "Psicólogo", new Vocabulary("paciente", "sessão", "sessões", "sessão"),
						week(day, CLOSED, day), List.of(ModuleKey.SCHEDULING),
						List.of(new Service("Sessão", null, 50, 180.0)), List.of(), 60);
			}
			case OTHER -> {
				List<TimeRange> day = List.of(TimeRange.of("09:00", "18:00"));
				yield new Template(type, "Outro", new Vocabulary("cliente", "serviço", "serviços", "atendimento"),
						week(day, CLOSED, day), List.of(ModuleKey.FAQ), List.of(), List.of(), 30);
			}
		};
	}
}
