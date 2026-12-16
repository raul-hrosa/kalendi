package com.rhrosa.automation.engine;

import java.math.BigDecimal;

public record ServiceInfo(String id, String name, String description, int durationMinutes, BigDecimal price) {
}
