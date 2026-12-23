package com.example.stockroom;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class StockroomApplicationTests {
    private static final JsonMapper JSON = new JsonMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext context;
    private static String url;

    @BeforeAll
    static void start() {
        context = SpringApplication.run(StockroomApplication.class, "--server.port=0", "--server.address=127.0.0.1");
        url = "http://127.0.0.1:" + context.getEnvironment().getRequiredProperty("local.server.port") + "/api";
    }

    @AfterAll
    static void stop() {
        if (context != null) context.close();
    }

    private HttpResponse<String> send(String method, String path, Object body, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url + path)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json");
        if (headers.length > 0) request.headers(headers);
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode call(int expected, String method, String path, Object body, String... headers) throws Exception {
        var response = send(method, path, body, headers);
        assertEquals(expected, response.statusCode(), response.body());
        return JSON.readTree(response.body().isEmpty() ? "null" : response.body());
    }

    private List<Integer> race(Callable<Integer> operation) throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var barrier = new CyclicBarrier(2);
            Callable<Integer> task = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return operation.call();
            };
            var a = executor.submit(task);
            var b = executor.submit(task);
            int x = a.get(20, TimeUnit.SECONDS), y = b.get(20, TimeUnit.SECONDS);
            return List.of(Math.min(x, y), Math.max(x, y));
        }
    }

    private String product() throws Exception {
        var body = Map.of("sku", UUID.randomUUID(), "name", "Adapter", "minimum", 2);
        long id = call(201, "POST", "/products", body).get("id").asLong();
        call(409, "POST", "/products", body);
        return "/products/" + id;
    }

    private Map<String, Object> change(long delta) {
        return Map.of("delta", delta, "note", "Test movement");
    }

    @Test
    void demoAssetsAreServed() throws Exception {
        for (String path : List.of("/", "/app.js", "/app.css")) {
            URI uri = URI.create(url).resolve(path);
            var response = HTTP.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertFalse(response.body().isBlank());
        }
    }

    @Test
    void onlyOneWriterCanTakeLastItem() throws Exception {
        String path = product();
        String moves = path + "/movements";
        call(200, "POST", moves, change(1), "Idempotency-Key", UUID.randomUUID().toString());
        assertEquals(List.of(200, 409), race(() -> send("POST", moves, change(-1),
                "Idempotency-Key", UUID.randomUUID().toString()).statusCode()));
        assertEquals(0, call(200, "GET", path, null).get("quantity").asLong());
        assertEquals(2, call(200, "GET", moves, null).size());
    }

    @Test
    void replayReturnsOriginalMovementAndConflictingReuseIsRejected() throws Exception {
        String path = product();
        String key = UUID.randomUUID().toString();
        String moves = path + "/movements";
        assertEquals(List.of(200, 200), race(() -> send("POST", moves, change(2), "Idempotency-Key", key).statusCode()));
        var stored = call(200, "GET", moves, null);
        assertEquals(1, stored.size());
        assertEquals(stored.get(0), call(200, "POST", moves, change(2), "Idempotency-Key", key));
        call(409, "POST", moves, change(3), "Idempotency-Key", key);
        assertEquals(2, call(200, "GET", path, null).get("quantity").asLong());
        for (var low : call(200, "GET", "/products?low=true", null))
            assertNotEquals(path, "/products/" + low.get("id").asLong());
    }

    @Test
    void failedRequestsLeaveNoHistory() throws Exception {
        String path = product() + "/movements";
        call(400, "POST", path, change(1));
        call(400, "POST", path, change(0), "Idempotency-Key", UUID.randomUUID().toString());
        call(409, "POST", path, change(-3), "Idempotency-Key", UUID.randomUUID().toString());
        call(404, "GET", "/products/-1", null);
        assertEquals(0, call(200, "GET", path, null).size());
    }
}
