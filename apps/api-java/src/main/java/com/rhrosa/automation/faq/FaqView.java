package com.rhrosa.automation.faq;

import java.util.List;
import java.util.UUID;

import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.engine.FaqItem;

/** Pergunta como o painel a recebe. Nas automáticas, {@code answer} é o texto que o bot envia hoje. */
public record FaqView(UUID id, String title, String answer, List<String> keywords, FaqItem.Source source,
		boolean active, int sortOrder, String createdAt, String updatedAt) {

	static FaqView of(FaqEntry f, String answer) {
		return new FaqView(f.getId(), f.getTitle(), answer, f.getKeywords(), f.getSource(), f.isActive(),
				f.getSortOrder(), Iso.format(f.getCreatedAt()), Iso.format(f.getUpdatedAt()));
	}
}
