package com.rhrosa.automation.demo;

import java.util.List;

/** Gerador determinístico (mulberry32): a mesma demonstração a cada restauração; só as datas mudam. */
final class DemoRandom {

	private int state;

	DemoRandom(long seed) {
		this.state = (int) seed;
	}

	double next() {
		state += 0x6d2b79f5;
		int t = state;
		t = (t ^ (t >>> 15)) * (t | 1);
		t ^= t + (t ^ (t >>> 7)) * (t | 61);
		return Integer.toUnsignedLong(t ^ (t >>> 14)) / 4294967296.0;
	}

	/** Inteiro de {@code min} a {@code max}, os dois incluídos. */
	int integer(int min, int max) {
		return min + (int) Math.floor(next() * (max - min + 1));
	}

	<T> T pick(List<T> items) {
		return items.get((int) Math.floor(next() * items.size()));
	}
}
