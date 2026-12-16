package com.rhrosa.automation.engine;

import static com.rhrosa.automation.engine.EngineFixtures.NOW;
import static com.rhrosa.automation.engine.EngineFixtures.option;
import static com.rhrosa.automation.engine.EngineFixtures.pick;
import static com.rhrosa.automation.engine.EngineFixtures.tenant;
import static com.rhrosa.automation.engine.EngineFixtures.text;
import static com.rhrosa.automation.engine.EngineFixtures.titles;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.rhrosa.automation.engine.EngineFixtures.Conversation;
import com.rhrosa.automation.engine.EngineFixtures.FakeDeps;

/** Os mesmos cenários do pacote TypeScript (packages/engine/test/engine.test.ts). */
class EngineTest {

	private static String firstText(Steps.Result r) {
		return r.replies().get(0).text();
	}

	private static Steps.Result toTimes(Conversation c) {
		Steps.Result r = c.send(text("agendar"));
		r = c.send(pick(r, "Clínica geral"));
		return c.send(pick(r, "Sex, 11/12"));
	}

	// --- exemplo da spec 5.7 ---

	@Test
	void schedulesDermatologyOnFridayAt1030InSevenBubbles() {
		FakeDeps fake = new FakeDeps();
		Conversation c = new Conversation(fake.deps, null, null);
		List<String> bubbles = new ArrayList<>();

		Steps.Result r = c.send(text("oi"));
		r.replies().forEach(x -> bubbles.add(x.text()));
		assertThat(firstText(r)).isEqualTo("Olá! Seja bem-vindo à Clínica Saúde. Como posso ajudar?");
		assertThat(titles(r)).containsExactly("Agendar consulta", "Tirar dúvidas", "Falar com atendente");
		assertThat(r.replies().get(0)).isInstanceOf(Outbound.Buttons.class);

		r = c.send(pick(r, "Agendar consulta"));
		r.replies().forEach(x -> bubbles.add(x.text()));
		assertThat(firstText(r)).isEqualTo("Qual especialidade você deseja?");
		assertThat(titles(r)).containsExactly("Clínica geral", "Dermatologia", "Cardiologia");

		r = c.send(text("2"));
		r.replies().forEach(x -> bubbles.add(x.text()));
		assertThat(r.state()).isEqualTo("scheduling.DATE_SELECTION");
		assertThat(titles(r).subList(0, 3)).containsExactly("Qui, 10/12", "Sex, 11/12", "Seg, 14/12");

		r = c.send(pick(r, "Sex, 11/12"));
		r.replies().forEach(x -> bubbles.add(x.text()));
		assertThat(firstText(r)).isEqualTo("Horários disponíveis em sex, 11/12:");
		assertThat(titles(r)).contains("10:30");

		r = c.send(pick(r, "10:30"));
		r.replies().forEach(x -> bubbles.add(x.text()));
		assertThat(firstText(r)).isEqualTo("Qual o nome do paciente?");

		r = c.send(text("Maria Souza"));
		r.replies().forEach(x -> bubbles.add(x.text()));
		assertThat(r.actions()).contains(new FlowAction.SetContactName("Maria Souza"));
		assertThat(firstText(r)).isEqualTo(
				"Confirma o agendamento?\n*Dermatologia*, sexta-feira 11/12/2026 às 10:30, em nome de Maria Souza.");

		r = c.send(pick(r, "Confirmar"));
		r.replies().forEach(x -> bubbles.add(x.text()));
		assertThat(r.state()).isEqualTo("scheduling.COMPLETED");
		assertThat(firstText(r)).isEqualTo("Agendamento confirmado! ✅ Te esperamos sex, 11/12, às 10:30.");
		assertThat(r.actions()).contains(
				new FlowAction.Outcome(ModuleKey.SCHEDULING, OutcomeType.APPOINTMENT_CREATED, "a1", null));
		assertThat(fake.busy.get(0).start()).isEqualTo(Instant.parse("2026-12-11T13:30:00Z"));
		assertThat(fake.busy.get(0).end()).isEqualTo(Instant.parse("2026-12-11T14:10:00Z"));
		assertThat(bubbles).hasSize(7);
	}

	@Test
	void skipsTheNameWhenTheContactAlreadyHasOne() {
		Conversation c = Conversation.named("João");
		Steps.Result r = toTimes(c);
		r = c.send(pick(r, "09:00"));
		assertThat(r.state()).isEqualTo("scheduling.CONFIRMATION");
		assertThat(firstText(r)).contains("em nome de João");
	}

	@Test
	void aTakenSlotAtConfirmationReturnsToAnUpdatedTimeList() {
		FakeDeps fake = new FakeDeps();
		Conversation c = new Conversation(fake.deps, "Ana", null);
		Steps.Result r = c.send(text("marcar"));
		r = c.send(pick(r, "Clínica geral"));
		r = c.send(pick(r, "Sex, 11/12"));
		r = c.send(pick(r, "09:00"));
		fake.simulateRace();
		r = c.send(pick(r, "Confirmar"));
		assertThat(r.state()).isEqualTo("scheduling.TIME_SELECTION");
		assertThat(firstText(r)).startsWith("Esse horário acabou de ser preenchido");
		assertThat(titles(r)).doesNotContain("09:00");
		assertThat(r.actions()).isEmpty();
	}

	@Test
	void changeGoesBackToDaysAndCancelGoesBackToTheMenu() {
		Conversation c = Conversation.named("Ana");
		Steps.Result r = toTimes(c);
		r = c.send(pick(r, "09:00"));
		r = c.send(pick(r, "Trocar horário"));
		assertThat(r.state()).isEqualTo("scheduling.DATE_SELECTION");
		r = c.send(pick(r, "Seg, 14/12"));
		c.send(pick(r, "13:00"));
		r = c.send(text("não"));
		assertThat(r.state()).isEqualTo("MAIN_MENU");
		assertThat(firstText(r)).startsWith("Tudo bem, a consulta não foi agendada");
	}

	@Test
	void pagesTimesWithSeeMoreTimes() {
		Conversation c = Conversation.named("Ana");
		Steps.Result r = toTimes(c);
		assertThat(titles(r)).hasSize(10);
		assertThat(titles(r).get(9)).isEqualTo("Ver mais horários");
		r = c.send(pick(r, "Ver mais horários"));
		// Primeira página: 08:00–11:30 e 13:00 (9 horários); a segunda começa em 13:30.
		assertThat(titles(r).get(0)).isEqualTo("13:30");
	}

	@Test
	void afterCompletionMenuRestartsAndCloseEnds() {
		Conversation c = Conversation.named("Ana");
		Steps.Result r = toTimes(c);
		r = c.send(pick(r, "09:00"));
		Steps.Result done = c.send(pick(r, "Confirmar"));
		r = c.send(pick(done, "Menu"));
		assertThat(r.actions()).containsExactly(new FlowAction.Restart());
		assertThat(r.state()).isEqualTo("MAIN_MENU");
		assertThat(firstText(r)).isEqualTo("Como posso ajudar?");

		Conversation c2 = Conversation.named("Ana");
		Steps.Result s = toTimes(c2);
		s = c2.send(pick(s, "09:30"));
		s = c2.send(pick(s, "Confirmar"));
		s = c2.send(pick(s, "Encerrar"));
		assertThat(s.state()).isEqualTo("CLOSED");
		assertThat(s.actions()).containsExactly(new FlowAction.Close());
	}

	// --- interpretação da entrada (5.4) ---

	@Test
	void acceptsTheServiceNameWithoutAccentsOrCase() {
		Conversation c = Conversation.start();
		c.send(text("agendar"));
		assertThat(c.send(text("CLINICA GERAL")).state()).isEqualTo("scheduling.DATE_SELECTION");
	}

	@Test
	void refusesAClickOnAnOldMessageOption() {
		Conversation c = Conversation.start();
		Steps.Result menu = c.send(text("oi"));
		c.send(pick(menu, "Agendar consulta"));
		Steps.Result r = c.send(option("day:2026-12-11", "Sex, 11/12"));
		assertThat(r.state()).isEqualTo("scheduling.SERVICE_SELECTION");
		assertThat(firstText(r)).startsWith("Não entendi");
	}

	@Test
	void aNumberOutsideTheListIsAnInvalidAnswer() {
		Conversation c = Conversation.start();
		c.send(text("agendar"));
		assertThat(firstText(c.send(text("7")))).startsWith("Não entendi");
	}

	// --- regras transversais (5.5) ---

	@Test
	void theThirdConsecutiveInvalidAnswerOffersAHuman() {
		Conversation c = Conversation.start();
		c.send(text("oi"));
		Steps.Result r = c.send(text("blablabla"));
		assertThat(firstText(r)).startsWith("Não entendi");
		assertThat(r.context().invalidCount).isEqualTo(1);
		r = c.send(text("xyz"));
		assertThat(r.context().invalidCount).isEqualTo(2);
		r = c.send(text("???"));
		assertThat(firstText(r)).isEqualTo("Ainda não consegui entender. Quer falar com um atendente?");
		assertThat(titles(r)).containsExactly("Falar com atendente", "Menu");
		// As opções do menu continuam valendo por número.
		r = c.send(text("1"));
		assertThat(r.state()).isEqualTo("scheduling.SERVICE_SELECTION");
	}

	@Test
	void globalCommandsWorkInAnyState() {
		Conversation c = Conversation.start();
		c.send(text("agendar"));
		Steps.Result r = c.send(text("Menu"));
		assertThat(r.state()).isEqualTo("MAIN_MENU");
		r = c.send(text("atendente"));
		assertThat(r.state()).isEqualTo("HUMAN_HANDOFF");
		assertThat(r.actions()).containsExactly(new FlowAction.Handoff());
		assertThat(firstText(r)).isEqualTo("Certo! Um atendente vai falar com você em breve.");
		assertThat(c.send(text("oi?")).replies()).isEmpty();
	}

	@Test
	void sairClosesTheConversation() {
		Steps.Result r = Conversation.start().send(text("sair"));
		assertThat(r.state()).isEqualTo("CLOSED");
		assertThat(r.actions()).containsExactly(new FlowAction.Close());
	}

	@Test
	void anExpiredExecutionRestartsWithTheNoticeInTheSameBubble() {
		Conversation c = new Conversation(new FakeDeps().deps, null, FlowContext.withIntro("expired"));
		Steps.Result r = c.send(text("oi"));
		assertThat(r.replies()).hasSize(1);
		assertThat(firstText(r)).isEqualTo(
				"Faz um tempo que não conversamos. Vamos recomeçar?\n\nOlá! Seja bem-vindo à Clínica Saúde. Como posso ajudar?");
	}

	@Test
	void anExpiredExecutionWithADirectRequestGoesStraightToIt() {
		Conversation c = new Conversation(new FakeDeps().deps, null, FlowContext.withIntro("expired"));
		assertThat(c.send(text("quero agendar")).state()).isEqualTo("scheduling.SERVICE_SELECTION");
	}

	@Test
	void aModuleTurnedOffMidConversationReturnsToTheMenuWithANotice() {
		FlowContext context = new FlowContext();
		context.scheduling = new FlowContext.Scheduling();
		context.scheduling.serviceId = "s1";
		context.scheduling.date = "2026-12-11";
		Steps.Result r = Engine.step(new Steps.Args("scheduling.TIME_SELECTION", context, text("09:00"), NOW,
				tenant(ModuleKey.FAQ), new ContactInfo(null), new FakeDeps().deps));
		assertThat(r.state()).isEqualTo("MAIN_MENU");
		assertThat(firstText(r)).startsWith("Essa opção não está mais disponível");
		assertThat(titles(r)).containsExactly("Tirar dúvidas", "Falar com atendente");
	}

	@Test
	void withoutServicesItWarnsAndReturnsToTheMenu() {
		Conversation c = new Conversation(new FakeDeps(List.of()).deps, null, null);
		c.send(text("oi"));
		Steps.Result r = c.send(text("agendar"));
		assertThat(r.state()).isEqualTo("MAIN_MENU");
		assertThat(firstText(r)).startsWith("No momento não há especialidades");
	}

	@Test
	void doesNotChangeTheReceivedContext() {
		FlowContext context = FlowContext.greeted();
		Engine.step(new Steps.Args("MAIN_MENU", context, text("agendar"), NOW, tenant(), new ContactInfo(null),
				new FakeDeps().deps));
		assertThat(context.greeted).isTrue();
		assertThat(context.scheduling).isNull();
		assertThat(context.invalidCount).isNull();
		assertThat(context.lastOptions).isNull();
	}

	// --- módulo Perguntas frequentes (5.8) ---

	@Test
	void menuShortcutAnswersDirectly() {
		Steps.Result r = Conversation.start().send(text("Qual o endereço?"));
		assertThat(r.state()).isEqualTo("faq.ANSWER");
		assertThat(firstText(r)).startsWith("Estamos na Rua Exemplo").endsWith("Posso ajudar com mais alguma coisa?");
		assertThat(r.actions()).containsExactly(new FlowAction.Outcome(ModuleKey.FAQ, OutcomeType.FAQ_ANSWERED, "f1", null));
	}

	@Test
	void topicListAndTheAutomaticHoursAnswer() {
		Conversation c = Conversation.start();
		Steps.Result r = c.send(text("oi"));
		r = c.send(pick(r, "Tirar dúvidas"));
		assertThat(titles(r)).containsExactly("Endereço", "Formas de pagamento", "Convênios",
				"Horário de funcionamento", "Outra pergunta");
		r = c.send(pick(r, "Horário de funcionamento"));
		assertThat(firstText(r)).contains("Seg a sex: 08:00–12:00 e 13:00–18:00").contains("Sáb a dom: fechado");
	}

	@Test
	void anUnansweredQuestionRecordsFaqUnansweredAndOffersAHuman() {
		Conversation c = Conversation.start();
		Steps.Result r = c.send(text("dúvida"));
		r = c.send(pick(r, "Outra pergunta"));
		assertThat(r.state()).isEqualTo("faq.FREE_TEXT");
		r = c.send(text("Vocês fazem exame de vista?"));
		assertThat(r.state()).isEqualTo("faq.NO_MATCH");
		assertThat(r.actions()).containsExactly(new FlowAction.Outcome(ModuleKey.FAQ, OutcomeType.FAQ_UNANSWERED, null,
				Map.of("question", "Vocês fazem exame de vista?")));
		r = c.send(pick(r, "Falar com atendente"));
		assertThat(r.state()).isEqualTo("HUMAN_HANDOFF");
	}

	@Test
	void theMostSpecificKeywordWins() {
		Steps.Result r = Conversation.start().send(text("aceita cartão do plano de saúde?"));
		assertThat(r.actions().get(0)).isEqualTo(new FlowAction.Outcome(ModuleKey.FAQ, OutcomeType.FAQ_ANSWERED, "f3", null));
	}

	@Test
	void formatsServicePricesInBrazilianReais() {
		assertThat(FaqModule.servicesAnswer(EngineFixtures.SERVICES)).isEqualTo(
				"• Clínica geral (30 min) — R$\u00a0150,00\n• Dermatologia (40 min)\n• Cardiologia (40 min)");
		assertThat(FaqModule.servicesAnswer(List.of())).isEqualTo("No momento não há opções disponíveis.");
	}

	// --- vocabulário por ramo ---

	@Test
	void aMenuWithMoreThanThreeOptionsBecomesAList() {
		TenantInfo t = tenant();
		TenantInfo many = new TenantInfo(t.name(), t.timezone(), t.vocabulary(), t.messages(), t.businessHours(),
				List.of(ModuleKey.SCHEDULING, ModuleKey.FAQ, ModuleKey.FAQ));
		Steps.Result r = Engine.step(new Steps.Args("MAIN_MENU", FlowContext.empty(), text("oi"), NOW, many,
				new ContactInfo(null), new FakeDeps().deps));
		assertThat(r.replies().get(0)).isInstanceOf(Outbound.Choices.class);
	}

	@Test
	void handbackSendsTheMenuWithTheHandbackMessage() {
		Steps.Result r = Engine.handback(tenant(), new ContactInfo(null), new FakeDeps().deps, NOW);
		assertThat(firstText(r)).isEqualTo("Voltei! Como posso ajudar?");
		assertThat(r.state()).isEqualTo("MAIN_MENU");
	}
}
