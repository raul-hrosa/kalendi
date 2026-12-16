package com.rhrosa.automation.engine;

import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Dados de teste do motor: a mesma clínica e o mesmo "agora" do pacote TypeScript. */
final class EngineFixtures {

	/** Quinta-feira, 10/12/2026, 09:00 em São Paulo. */
	static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
	static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

	private EngineFixtures() {
	}

	static BusinessHours clinicHours() {
		List<TimeRange> weekday = List.of(TimeRange.of("08:00", "12:00"), TimeRange.of("13:00", "18:00"));
		Map<Weekday, List<TimeRange>> days = new EnumMap<>(Weekday.class);
		for (Weekday day : List.of(Weekday.MON, Weekday.TUE, Weekday.WED, Weekday.THU, Weekday.FRI)) {
			days.put(day, weekday);
		}
		return new BusinessHours(days);
	}

	static Availability.Rules rules() {
		return new Availability.Rules(clinicHours(), 30, 120, 14, SAO_PAULO);
	}

	static final Vocabulary CLINIC_VOCABULARY = new Vocabulary("paciente", "especialidade", "especialidades", "consulta");

	static final List<ServiceInfo> SERVICES = List.of(
			new ServiceInfo("s1", "Clínica geral", null, 30, new java.math.BigDecimal("150.00")),
			new ServiceInfo("s2", "Dermatologia", null, 40, null), new ServiceInfo("s3", "Cardiologia", null, 40, null));

	static final List<FaqItem> FAQS = List.of(
			new FaqItem("f1", "Endereço",
					"Estamos na Rua Exemplo, 123, sala 4. Há estacionamento conveniado em frente.",
					List.of("endereco", "onde fica", "localizacao", "como chegar"), FaqItem.Source.MANUAL),
			new FaqItem("f2", "Formas de pagamento", "Aceitamos Pix, cartões de débito e crédito (até 3x) e dinheiro.",
					List.of("pagamento", "pix", "cartao", "parcela"), FaqItem.Source.MANUAL),
			new FaqItem("f3", "Convênios",
					"Atendemos os convênios Saúde Mais e Vida Plena. Traga a carteirinha e um documento.",
					List.of("convenio", "plano de saude", "carteirinha"), FaqItem.Source.MANUAL),
			new FaqItem("auto-hours", "Horário de funcionamento", "", List.of("horario", "abre", "fecha"),
					FaqItem.Source.AUTO_HOURS));

	static TenantInfo tenant(ModuleKey... modules) {
		List<ModuleKey> enabled = modules.length == 0 ? List.of(ModuleKey.SCHEDULING, ModuleKey.FAQ) : List.of(modules);
		return new TenantInfo("Clínica Saúde", SAO_PAULO, CLINIC_VOCABULARY, BotMessages.DEFAULT, clinicHours(), enabled);
	}

	/** Agenda em memória com as mesmas regras do banco (sem sobreposição). */
	static final class FakeDeps {
		final List<Availability.Busy> busy = new java.util.ArrayList<>();
		private boolean raceOnce;
		private final List<ServiceInfo> services;
		final Ports.Deps deps;

		FakeDeps() {
			this(SERVICES);
		}

		FakeDeps(List<ServiceInfo> services) {
			this.services = services;
			this.deps = new Ports.Deps(new Ports.Catalog() {
				@Override
				public List<ServiceInfo> listServices() {
					return FakeDeps.this.services;
				}

				@Override
				public List<FaqItem> listFaq() {
					return FAQS;
				}
			}, new Ports.Slots() {
				@Override
				public List<java.time.LocalDate> listDays(ServiceInfo s, Instant now) {
					return Availability.availableDays(rules(), s.durationMinutes(), now, busy, 10);
				}

				@Override
				public List<Instant> listTimes(ServiceInfo s, java.time.LocalDate date, Instant now) {
					return Availability.slotsForDay(rules(), date, s.durationMinutes(), now, busy);
				}
			}, request -> {
				if (raceOnce) {
					raceOnce = false;
					busy.add(new Availability.Busy(request.startsAt(), request.endsAt()));
				}
				boolean clash = busy.stream()
						.anyMatch(b -> request.startsAt().isBefore(b.end()) && b.start().isBefore(request.endsAt()));
				if (clash) {
					return Ports.BookingResult.failed(Ports.BookingResult.Reason.SLOT_TAKEN);
				}
				busy.add(new Availability.Busy(request.startsAt(), request.endsAt()));
				return Ports.BookingResult.booked("a" + busy.size());
			});
		}

		/** Outra pessoa confirma o mesmo horário logo antes da próxima reserva. */
		void simulateRace() {
			raceOnce = true;
		}
	}

	static Inbound text(String t) {
		return new Inbound.Text(t);
	}

	static Inbound option(String id, String title) {
		return new Inbound.Option(id, title);
	}

	/** Conversa: guarda estado e contexto entre os passos, como o runner faria. */
	static final class Conversation {
		String state = Steps.MAIN_MENU;
		FlowContext context;
		ContactInfo contact;
		private final Ports.Deps deps;
		private final ModuleKey[] modules;

		Conversation(Ports.Deps deps, String contactName, FlowContext context, ModuleKey... modules) {
			this.deps = deps;
			this.contact = new ContactInfo(contactName);
			this.context = context == null ? FlowContext.empty() : context;
			this.modules = modules;
		}

		static Conversation start() {
			return new Conversation(new FakeDeps().deps, null, null);
		}

		static Conversation named(String name) {
			return new Conversation(new FakeDeps().deps, name, null);
		}

		Steps.Result send(Inbound input) {
			Steps.Result result = Engine.step(new Steps.Args(state, context, input, NOW, tenant(modules), contact, deps));
			state = result.state();
			context = result.context();
			for (FlowAction a : result.actions()) {
				if (a instanceof FlowAction.SetContactName n) {
					contact = new ContactInfo(n.name());
				}
			}
			return result;
		}
	}

	static List<String> titles(Steps.Result result) {
		Outbound reply = result.replies().get(result.replies().size() - 1);
		return switch (reply) {
			case Outbound.Buttons b -> b.buttons().stream().map(Outbound.Button::title).toList();
			case Outbound.Choices c -> c.items().stream().map(Outbound.Item::title).toList();
			case Outbound.Plain p -> List.of();
		};
	}

	/** Item/botão da última resposta pelo título. */
	static Inbound pick(Steps.Result result, String title) {
		Outbound reply = result.replies().get(result.replies().size() - 1);
		List<MenuOption> options = Framework.optionsOf(reply);
		return options.stream().filter(o -> o.title().equals(title)).findFirst()
				.map(o -> (Inbound) new Inbound.Option(o.id(), o.title()))
				.orElseThrow(() -> new AssertionError("Sem opção \"" + title + "\" em " + titles(result)));
	}
}
