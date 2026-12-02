package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.infrastructure.config.GeminiProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 6013: the service started streaming, then reported "The request timed out" — now retried. */
class GeminiStreamRetryTest {

    private static final String TIMEOUT_EVENT = "data: {\"error\":{\"code\":504,\"message\":\"The request timed out. Please try again.\",\"status\":\"DEADLINE_EXCEEDED\"}}\n\n";
    private static final String OK_EVENT = "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{\\\"groups\\\":[],\\\"questions\\\":[]}\"}]},\"finishReason\":\"STOP\"}]}\n\n";

    private static GeminiExtractionClient clientFor(HttpServer server) {
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/models";
        return new GeminiExtractionClient(new GeminiProperties("test-key", url, "model", 30, 30, 2, 1000, 10, 1), new ObjectMapper());
    }

    private static HttpServer serve(AtomicInteger calls, String... replies) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            String reply = replies[Math.min(calls.getAndIncrement(), replies.length - 1)];
            byte[] body = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        return server;
    }

    @Test
    void aTimeoutReportedMidStreamIsRetried() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = serve(calls, TIMEOUT_EVENT, OK_EVENT);
        try {
            GeminiChunkResult result = clientFor(server).extractChunk(new byte[] {1}, PaperLanguage.ENGLISH,
                    new ExtractionOptions(false, false), (page, questions) -> { });
            assertThat(calls.get()).isEqualTo(2);
            assertThat(result.rows()).isEmpty();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void aLastingProblemStillFailsAfterTheRetries() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = serve(calls, TIMEOUT_EVENT);
        try {
            assertThatThrownBy(() -> clientFor(server).extractChunk(new byte[] {1}, PaperLanguage.ENGLISH,
                    new ExtractionOptions(false, false), (page, questions) -> { }))
                    .isInstanceOf(GeminiExtractionException.class)
                    .hasMessageContaining("timed out");
            assertThat(calls.get()).isEqualTo(3); // first try + 2 retries
        } finally {
            server.stop(0);
        }
    }
}
