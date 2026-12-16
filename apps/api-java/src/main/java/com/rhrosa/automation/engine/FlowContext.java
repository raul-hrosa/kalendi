package com.rhrosa.automation.engine;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Estado da conversa guardado em AutomationExecution.context (JSON). Os nomes seguem o contrato do
 * NestJS: execuções em andamento continuam valendo depois da troca de backend.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowContext {

	public List<MenuOption> lastOptions;
	public Integer invalidCount;
	public Boolean greeted;
	/** Motivo do início da execução, mostrado na primeira mensagem do menu: "expired" ou "handback". */
	public String intro;
	public String notice;
	public Scheduling scheduling;

	@JsonInclude(JsonInclude.Include.NON_NULL)
	public static class Scheduling {
		public String serviceId;
		/** Data local, YYYY-MM-DD. */
		public String date;
		/** Instante UTC em ISO 8601. */
		public String startsAt;
		public String customerName;
		public Integer timePage;

		Scheduling copy() {
			Scheduling c = new Scheduling();
			c.serviceId = serviceId;
			c.date = date;
			c.startsAt = startsAt;
			c.customerName = customerName;
			c.timePage = timePage;
			return c;
		}
	}

	public static FlowContext empty() {
		return new FlowContext();
	}

	public static FlowContext greeted() {
		FlowContext c = new FlowContext();
		c.greeted = true;
		return c;
	}

	public static FlowContext withIntro(String intro) {
		FlowContext c = new FlowContext();
		c.intro = intro;
		return c;
	}

	public FlowContext copy() {
		FlowContext c = new FlowContext();
		c.lastOptions = lastOptions == null ? null : List.copyOf(lastOptions);
		c.invalidCount = invalidCount;
		c.greeted = greeted;
		c.intro = intro;
		c.notice = notice;
		c.scheduling = scheduling == null ? null : scheduling.copy();
		return c;
	}

	public Scheduling scheduling() {
		if (scheduling == null) {
			scheduling = new Scheduling();
		}
		return scheduling;
	}
}
