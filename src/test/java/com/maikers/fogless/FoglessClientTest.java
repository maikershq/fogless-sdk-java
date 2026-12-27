package com.maikers.fogless;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maikers.fogless.FoglessModels.*;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FoglessClientTest {
    private static final String VECTOR_PEM =
        "-----BEGIN PUBLIC KEY-----\n" +
        "MCowBQYDK2VwAyEAwOmKXueN/zmyka5RUS3Km8VFebBNQpa4G5JGYdSewI0=\n" +
        "-----END PUBLIC KEY-----\n";

    private static final McpReceipt VECTOR_RECEIPT = new McpReceipt(
        1, "Ed25519", "fgl-ed25519-4be46d60d6d9e7f9", "price_check",
        "6cda80e346b6771e2530a675dc347bece2d72e5dabcb3b66dbc68024f9229c12",
        486481447L,
        "ccbc6726842d83aea07933c211d212d83713fd67442f8d13bd743ad93fb89bc3",
        "c51857d29b203dc6492f711ed550a2991ef30c99c2f290c2a822823a62bbdde0",
        "2026-12-27T05:30:00.000Z",
        "hPD0VPoPUgfRJKAegDjh192FwTqLaFfv2xnhZlA8aVC5h4jehc6yU32h5rtUONxzqNPdS_4ZfHb7DsZ_oA_GAQ"
    );

    @Test
    void canonicalAndEd25519Vector() throws Exception {
        ObjectMapper m = new ObjectMapper();
        assertEquals("{\"a\":{\"c\":3,\"d\":4},\"b\":2}", CanonicalJson.serialize(m.readTree("{\"b\":2,\"a\":{\"d\":4,\"c\":3}}")));
        assertTrue(CanonicalJson.verifyReceipt(VECTOR_RECEIPT, VECTOR_PEM));
        McpReceipt tampered = new McpReceipt(
            1, "Ed25519", VECTOR_RECEIPT.keyId(), "price_check", VECTOR_RECEIPT.argsHash(), 1L,
            VECTOR_RECEIPT.coverageHash(), VECTOR_RECEIPT.resultSha256(), VECTOR_RECEIPT.issuedAt(), VECTOR_RECEIPT.sig()
        );
        assertFalse(CanonicalJson.verifyReceipt(tampered, VECTOR_PEM));
    }

    @Test
    void rpcMcpAndErrorMapping() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/health", ex -> respond(ex, 200, "{\"ok\":true}", Map.of()));
        server.createContext("/.well-known/fogless-receipt-key.json", ex -> respond(ex, 200,
            mapper.writeValueAsString(Map.of(
                "issuer", "https://fogless.example", "format", "fogless-mcp-receipt-v1",
                "alg", "Ed25519", "keyId", VECTOR_RECEIPT.keyId(), "ephemeral", true,
                "publicKeyPem", VECTOR_PEM, "publicKeyJwk", Map.of()
            )), Map.of()));
        server.createContext("/api/rpc", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (body.trim().startsWith("[")) {
                respond(ex, 200, "[{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"ok\":true}},{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"ok\":true}}]",
                    Map.of("X-Fogless-Credits-Cost", "3"));
            } else if (body.contains("getTransaction")) {
                respond(ex, 200, "{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{\"code\":-32601,\"message\":\"not supported\",\"data\":{\"notValidatorRpc\":true,\"hint\":\"Use fogless_getSignatureEffects\"}}}", Map.of());
            } else {
                respond(ex, 200, "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"tipSlot\":486481447}}",
                    Map.of("X-Fogless-Credits-Cost", "1", "X-Fogless-Credits-Remaining", "2499"));
            }
        });
        server.createContext("/mcp", ex -> {
            assertEquals("2026-07-28", ex.getRequestHeaders().getFirst("MCP-Protocol-Version"));
            String payload = mapper.writeValueAsString(Map.of(
                "jsonrpc", "2.0", "id", 1,
                "result", Map.of(
                    "isError", false,
                    "content", List.of(Map.of("type", "text", "text", "SOL price ok")),
                    "structuredContent", Map.of(
                        "ok", true, "priceUsd", 182.5,
                        "coverage", Map.of("complete", true),
                        "receipt", VECTOR_RECEIPT
                    )
                )
            ));
            respond(ex, 200, payload, Map.of("X-Fogless-Sync-State", "live", "X-Fogless-Lag-Slots", "0", "X-Fogless-Tier", "vip"));
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            FoglessClient client = FoglessClient.builder()
                .baseUrl(base)
                .apiKey("fgl_testkey1234567890123456789012345678901234")
                .maxRetries(0)
                .build();

            assertTrue(client.health().get("ok").asBoolean());
            RpcResponse fresh = client.getFreshness();
            assertEquals(486481447L, fresh.result().get("tipSlot").asLong());
            assertEquals(2499L, fresh.credits().remaining());

            RpcBatchResponse batch = client.rpcBatch(List.of(new RpcBatchItem("fogless_getFreshness"), new RpcBatchItem("fogless_getOverview")));
            assertEquals(2, batch.results().size());

            FoglessException.MethodNotSupportedException ex = assertThrows(
                FoglessException.MethodNotSupportedException.class,
                () -> client.rpcCall("getTransaction", null)
            );
            assertTrue(ex.isNotValidatorRpc());

            McpToolResult tool = client.mcpCallTool("price_check", Map.of("mint", "So11111111111111111111111111111111111111112"), true);
            assertEquals(Boolean.TRUE, tool.receiptVerified());
            assertEquals("live", tool.sync().state());
        } finally {
            server.stop(0);
        }
    }

    private static void respond(com.sun.net.httpserver.HttpExchange ex, int status, String body, Map<String, String> headers) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        headers.forEach((k, v) -> ex.getResponseHeaders().add(k, v));
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
