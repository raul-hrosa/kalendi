package com.rhrosa.automation.engine;

import java.util.List;

public record FaqItem(String id, String title, String answer, List<String> keywords, Source source) {

	public enum Source { MANUAL, AUTO_SERVICES, AUTO_HOURS }
}
