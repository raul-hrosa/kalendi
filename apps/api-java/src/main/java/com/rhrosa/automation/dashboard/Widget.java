package com.rhrosa.automation.dashboard;

import java.util.List;

/**
 * Widgets do dashboard (spec 7.8): o front só desenha estes quatro tipos, então um módulo novo não exige tela nova.
 * O campo {@code kind} diz qual é.
 */
public sealed interface Widget {

	/** Identificador estável, ex.: {@code core.conversations}, {@code scheduling.funnel}. */
	String key();

	/** {@code core} para o núcleo; senão o módulo que fornece o widget. */
	String module();

	record Kpi(String key, String module, String title, String description, String kind, Number value, String format,
			List<Part> breakdown) implements Widget {

		public record Part(String key, String label, long value) {
		}

		static Kpi of(String key, String module, String title, Number value) {
			return new Kpi(key, module, title, null, "kpi", value, "number", List.of());
		}

		Kpi described(String text) {
			return new Kpi(key, module, title, text, kind, value, format, breakdown);
		}

		Kpi formatted(String newFormat) {
			return new Kpi(key, module, title, description, kind, value, newFormat, breakdown);
		}

		Kpi withBreakdown(List<Part> parts) {
			return new Kpi(key, module, title, description, kind, value, format, parts);
		}
	}

	record Funnel(String key, String module, String title, String description, String kind,
			List<DashboardViews.FunnelStep> steps, String biggestLossStep,
			List<DashboardViews.Abandonment> abandonment) implements Widget {

		static Funnel of(String key, String module, String title, String description,
				DashboardViews.FunnelData data) {
			return new Funnel(key, module, title, description, "funnel", data.steps(), data.biggestLossStep(),
					data.abandonment());
		}
	}

	record Item(String id, String title, String subtitle, String timestamp, String badge, String href) {
	}

	record ListOf(String key, String module, String title, String description, String kind, List<Item> items,
			String emptyText) implements Widget {

		static ListOf of(String key, String module, String title, String emptyText, List<Item> items) {
			return new ListOf(key, module, title, null, "list", items, emptyText);
		}
	}

	record Point(String date, long value) {
	}

	record Line(String key, String label, List<Point> points) {
	}

	record Timeseries(String key, String module, String title, String description, String kind, List<Line> series)
			implements Widget {

		static Timeseries of(String key, String module, String title, List<Line> series) {
			return new Timeseries(key, module, title, null, "timeseries", series);
		}
	}
}
