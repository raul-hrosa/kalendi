package com.rhrosa.automation.support;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A Graph API da Meta, simulada num servidor HTTP local (um por JVM, porta aleatória). Sem programação, responde 200
 * com um wamid novo; {@link #enqueue} programa as próximas respostas e {@link #enqueueDrop} derruba a conexão.
 */
public final class GraphApiStub {

	public record Call(String path, String authorization, JsonNode body) {
	}

	private record Reply(int status, String body, boolean drop) {
	}

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final HttpServer SERVER = start();
	private static final Queue<Reply> SCRIPT = new ConcurrentLinkedQueue<>();
	private static final List<Call> CALLS = new CopyOnWriteArrayList<>();
	private static final AtomicInteger WAMIDS = new AtomicInteger();

	private GraphApiStub() {
	}

	private static HttpServer start() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/", GraphApiStub::handle);
			server.start();
			return server;
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	public static String url() {
		return "http://127.0.0.1:" + SERVER.getAddress().getPort();
	}

	public static void reset() {
		SCRIPT.clear();
		CALLS.clear();
	}

	public static void enqueue(int status, String body) {
		SCRIPT.add(new Reply(status, body, false));
	}

	public static void enqueueError(int status, int code) {
		enqueue(status, "{\"error\":{\"message\":\"erro simulado\",\"code\":" + code + "}}");
	}

	public static void enqueueDrop() {
		SCRIPT.add(new Reply(0, null, true));
	}

	public static List<Call> calls() {
		return List.copyOf(CALLS);
	}

	/** O último wamid devolvido pelo stub. */
	public static String lastWamid() {
		return "wamid.out." + WAMIDS.get();
	}

	private static void handle(HttpExchange exchange) throws IOException {
		String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		CALLS.add(new Call(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"),
				JSON.readTree(body)));
		Reply reply = SCRIPT.poll();
		if (reply != null && reply.drop()) {
			exchange.close();
			return;
		}
		int status = reply == null ? 200 : reply.status();
		String payload = reply == null ? "{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.out."
				+ WAMIDS.incrementAndGet() + "\"}]}" : reply.body();
		byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}
}
