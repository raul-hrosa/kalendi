package com.rhrosa.automation.support;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** O Asaas simulado num servidor HTTP local (um por JVM). Sem programação, cria cliente, assinatura e a fatura. */
public final class AsaasStub {

	public record Call(String method, String path, String accessToken, String body) {
	}

	private record Reply(int status, String body) {
	}

	private static final HttpServer SERVER = start();
	private static final Map<String, Queue<Reply>> SCRIPT = new ConcurrentHashMap<>();
	private static final List<Call> CALLS = new CopyOnWriteArrayList<>();
	private static final AtomicInteger SEQ = new AtomicInteger();

	private AsaasStub() {
	}

	private static HttpServer start() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/", AsaasStub::handle);
			server.start();
			return server;
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	public static String url() {
		return "http://127.0.0.1:" + SERVER.getAddress().getPort() + "/v3";
	}

	public static void reset() {
		SCRIPT.clear();
		CALLS.clear();
	}

	public static void script(String method, String pathPrefix, int status, String body) {
		SCRIPT.computeIfAbsent(method + " " + pathPrefix, k -> new ConcurrentLinkedQueue<>()).add(new Reply(status, body));
	}

	public static List<Call> calls(String method, String pathPrefix) {
		return CALLS.stream().filter(c -> c.method().equals(method) && c.path().startsWith(pathPrefix)).toList();
	}

	public static List<Call> calls() {
		return List.copyOf(CALLS);
	}

	private static void handle(HttpExchange x) throws IOException {
		String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		String method = x.getRequestMethod();
		String path = x.getRequestURI().getPath().replaceFirst("^/v3", "");
		CALLS.add(new Call(method, path, x.getRequestHeaders().getFirst("access_token"), body));
		Reply reply = null;
		for (var entry : SCRIPT.entrySet()) {
			if ((method + " " + path).startsWith(entry.getKey())) {
				reply = entry.getValue().poll();
				if (reply != null) {
					break;
				}
			}
		}
		if (reply == null) {
			reply = defaults(method, path);
		}
		byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
		x.getResponseHeaders().add("Content-Type", "application/json");
		x.sendResponseHeaders(reply.status(), bytes.length);
		x.getResponseBody().write(bytes);
		x.close();
	}

	private static Reply defaults(String method, String path) {
		int n = SEQ.incrementAndGet();
		if (method.equals("POST") && path.equals("/customers")) {
			return new Reply(200, "{\"id\":\"cus_" + n + "\"}");
		}
		if (method.equals("POST") && path.equals("/subscriptions")) {
			return new Reply(200, "{\"id\":\"sub_" + n + "\"}");
		}
		if (method.equals("GET") && path.matches("/subscriptions/[^/]+/payments")) {
			return new Reply(200, "{\"data\":[{\"invoiceUrl\":\"https://asaas.test/i/" + n + "\"}]}");
		}
		if (method.equals("PUT") && path.startsWith("/subscriptions/")) {
			return new Reply(200, "{\"id\":\"" + path.substring("/subscriptions/".length()) + "\"}");
		}
		if (method.equals("DELETE") && path.startsWith("/subscriptions/")) {
			return new Reply(200, "{\"deleted\":true}");
		}
		return new Reply(404, "{}");
	}
}
