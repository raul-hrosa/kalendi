package com.rhrosa.automation.support;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * O Google (OAuth e Agenda) simulado num servidor HTTP local, um por JVM. Sem programação, concede acesso, cria
 * eventos com link do Meet e aceita mover, apagar e revogar. {@link #script} programa as próximas respostas de uma rota.
 */
public final class GoogleApiStub {

	public record Call(String method, String path, String query, String authorization, String contentType, String body) {
	}

	private record Reply(int status, String body, boolean drop) {
	}

	private static final HttpServer SERVER = start();
	private static final Map<String, Queue<Reply>> SCRIPT = new ConcurrentHashMap<>();
	private static final List<Call> CALLS = new CopyOnWriteArrayList<>();
	private static final AtomicInteger SEQ = new AtomicInteger();
	/** O e-mail que o id_token da troca de código informa. */
	public static volatile String googleEmail = "psi@gmail.com";

	private GoogleApiStub() {
	}

	private static HttpServer start() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/", GoogleApiStub::handle);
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
		googleEmail = "psi@gmail.com";
	}

	/** Próxima resposta de {@code METHOD /caminho} (prefixo do caminho). */
	public static void script(String method, String pathPrefix, int status, String body) {
		SCRIPT.computeIfAbsent(method + " " + pathPrefix, k -> new ConcurrentLinkedQueue<>()).add(new Reply(status, body, false));
	}

	public static void scriptDrop(String method, String pathPrefix) {
		SCRIPT.computeIfAbsent(method + " " + pathPrefix, k -> new ConcurrentLinkedQueue<>()).add(new Reply(0, null, true));
	}

	public static List<Call> calls() {
		return List.copyOf(CALLS);
	}

	public static List<Call> calls(String method, String pathPrefix) {
		return CALLS.stream().filter(c -> c.method().equals(method) && c.path().startsWith(pathPrefix)).toList();
	}

	private static void handle(HttpExchange x) throws IOException {
		String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		String method = x.getRequestMethod();
		String path = x.getRequestURI().getPath();
		CALLS.add(new Call(method, path, x.getRequestURI().getRawQuery(), x.getRequestHeaders().getFirst("Authorization"),
				x.getRequestHeaders().getFirst("Content-Type"), body));
		Reply reply = null;
		for (var entry : SCRIPT.entrySet()) {
			if ((method + " " + path).startsWith(entry.getKey())) {
				reply = entry.getValue().poll();
				if (reply != null) {
					break;
				}
			}
		}
		if (reply != null && reply.drop()) {
			x.close();
			return;
		}
		if (reply == null) {
			reply = defaults(method, path, body);
		}
		byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
		x.getResponseHeaders().add("Content-Type", "application/json");
		x.sendResponseHeaders(reply.status(), reply.status() == 204 ? -1 : bytes.length);
		if (reply.status() != 204) {
			x.getResponseBody().write(bytes);
		}
		x.close();
	}

	private static Reply defaults(String method, String path, String body) {
		if (method.equals("POST") && path.equals("/token")) {
			if (body.contains("grant_type=authorization_code")) {
				String payload = Base64.getUrlEncoder().withoutPadding()
						.encodeToString(("{\"email\":\"" + googleEmail + "\"}").getBytes(StandardCharsets.UTF_8));
				return new Reply(200, "{\"access_token\":\"at-" + SEQ.incrementAndGet() + "\",\"refresh_token\":\"rt-"
						+ SEQ.incrementAndGet() + "\",\"expires_in\":3600,\"id_token\":\"h." + payload + ".s\"}", false);
			}
			return new Reply(200, "{\"access_token\":\"at-" + SEQ.incrementAndGet() + "\",\"expires_in\":3600}", false);
		}
		if (method.equals("POST") && path.equals("/revoke")) {
			return new Reply(200, "{}", false);
		}
		if (method.equals("POST") && path.equals("/events")) {
			int n = SEQ.incrementAndGet();
			return new Reply(200, "{\"id\":\"evt-" + n + "\",\"hangoutLink\":\"https://meet.google.com/abc-" + n + "\"}", false);
		}
		if (method.equals("PATCH") && path.startsWith("/events/")) {
			return new Reply(200, "{}", false);
		}
		if (method.equals("DELETE") && path.startsWith("/events/")) {
			return new Reply(204, "", false);
		}
		return new Reply(404, "{}", false);
	}
}
