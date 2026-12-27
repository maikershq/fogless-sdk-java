package com.maikers.fogless;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maikers.fogless.FoglessModels.*;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public final class FoglessClient {
    public static final String DEFAULT_BASE_URL = "https://fogless.xyz";
    public static final int RPC_MAX_BATCH = 10;
    public static final String MCP_PROTOCOL_VERSION = "2026-07-28";
    private static final String VERSION_META = "io.modelcontextprotocol/protocolVersion";
    private static final String CLIENT_CAPS_META = "io.modelcontextprotocol/clientCapabilities";

    private final String apiKey;
    private final String baseUrl;
    private final Duration timeout;
    private final int maxRetries;
    private final String defaultToolset;
    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicLong seq = new AtomicLong(1);
    private volatile ReceiptKeyDocument cachedKey;

    private FoglessClient(Builder b) {
        String envKey = System.getenv("FOGLESS_API_KEY");
        String raw = b.apiKey != null ? b.apiKey : envKey;
        this.apiKey = raw != null && !raw.isBlank() ? raw.trim() : null;
        this.baseUrl = b.baseUrl.replaceAll("/+$", "");
        this.timeout = b.timeout;
        this.maxRetries = Math.max(0, b.maxRetries);
        this.defaultToolset = b.toolset;
        this.http = b.httpClient != null ? b.httpClient : HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    public static Builder builder() { return new Builder(); }
    public static FoglessClient fromEnv() { return builder().build(); }

    public static final class Builder {
        private String apiKey;
        private String baseUrl = DEFAULT_BASE_URL;
        private Duration timeout = Duration.ofSeconds(30);
        private int maxRetries = 2;
        private String toolset = "all";
        private HttpClient httpClient;

        public Builder apiKey(String apiKey) { this.apiKey = apiKey; return this; }
        public Builder baseUrl(String baseUrl) { this.baseUrl = baseUrl; return this; }
        public Builder timeout(Duration timeout) { this.timeout = timeout; return this; }
        public Builder maxRetries(int maxRetries) { this.maxRetries = maxRetries; return this; }
        public Builder toolset(String toolset) { this.toolset = toolset; return this; }
        public Builder httpClient(HttpClient client) { this.httpClient = client; return this; }
        public FoglessClient build() { return new FoglessClient(this); }
    }

    private HttpResponse<String> send(String method, String path, boolean auth, Map<String, String> extraHeaders, String body, String accept) {
        if (auth && apiKey == null) {
            throw new FoglessException.AuthException(
                "Fogless API key required. Pass apiKey() or set FOGLESS_API_KEY (https://fogless.xyz/agents).", 401, -32001, null
            );
        }
        String url = baseUrl + (path.startsWith("/") ? path : "/" + path);
        int attempt = 0;
        while (true) {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Accept", accept != null ? accept : "application/json")
                .header("User-Agent", "fogless-sdk-java/0.1.0");
            if (body != null) rb.header("Content-Type", "application/json");
            if (extraHeaders != null) extraHeaders.forEach(rb::header);
            if (auth) rb.header("Authorization", "Bearer " + apiKey);
            if ("POST".equals(method)) rb.POST(HttpRequest.BodyPublishers.ofString(body != null ? body : ""));
            else rb.GET();

            HttpResponse<String> resp;
            try {
                resp = http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            } catch (java.net.http.HttpTimeoutException e) {
                throw new FoglessException.TimeoutException("Fogless request timed out", 504, -32054, null);
            } catch (Exception e) {
                throw new FoglessException("Fogless network error: " + e.getMessage(), e);
            }

            if ((resp.statusCode() == 429 || resp.statusCode() == 503) && attempt < maxRetries) {
                Integer wait = intHeader(resp.headers(), "X-Fogless-Retry-After-Jitter");
                if (wait == null) wait = intHeader(resp.headers(), "Retry-After");
                int sec = Math.min(30, Math.max(1, wait != null ? wait : 1));
                attempt++;
                try { Thread.sleep(sec * 1000L); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                continue;
            }
            return resp;
        }
    }

    private JsonNode getJson(String path, boolean auth) {
        HttpResponse<String> resp = send("GET", path, auth, null, null, "application/json");
        JsonNode parsed = parseJson(resp.body());
        if (resp.statusCode() >= 400) {
            throw FoglessException.mapRpcError(0, extractError(parsed, resp.statusCode()), resp.statusCode(), null,
                intHeader(resp.headers(), "Retry-After"), intHeader(resp.headers(), "X-Fogless-Retry-After-Jitter"));
        }
        return parsed;
    }

    // Public REST endpoints
    public JsonNode health() { return getJson("/api/health", false); }
    public JsonNode network() { return getJson("/api/network", false); }
    public JsonNode longTail() { return getJson("/api/long-tail", false); }
    public JsonNode priceSources(String mint) {
        String p = mint != null && !mint.isBlank()
            ? "/api/price-sources?mint=" + URLEncoder.encode(mint, StandardCharsets.UTF_8)
            : "/api/price-sources";
        return getJson(p, false);
    }
    public ReceiptKeyDocument receiptKey() {
        try {
            return mapper.treeToValue(getJson("/.well-known/fogless-receipt-key.json", false), ReceiptKeyDocument.class);
        } catch (Exception e) {
            throw new FoglessException("Failed to parse receipt key document", e);
        }
    }
    public String llmsTxt() {
        HttpResponse<String> resp = send("GET", "/llms.txt", false, null, null, "text/plain");
        if (resp.statusCode() >= 400) throw new FoglessException("Fogless HTTP " + resp.statusCode(), resp.statusCode(), null, null);
        return resp.body();
    }

    // Encoded Archive SQL (/api/encoded/sql)
    public JsonNode sqlSchema() { return getJson("/api/encoded/sql", true); }
    public JsonNode sqlQuery(SqlQueryParams params) {
        try {
            ObjectNode body = mapper.createObjectNode().put("sql", params.sql());
            if (params.from() != null) body.put("from", params.from());
            if (params.to() != null) body.put("to", params.to());
            HttpResponse<String> resp = send("POST", "/api/encoded/sql", true, null, mapper.writeValueAsString(body), "application/json");
            JsonNode parsed = parseJson(resp.body());
            if (resp.statusCode() >= 400) {
                throw FoglessException.mapRpcError(0, extractError(parsed, resp.statusCode()), resp.statusCode(), null,
                    intHeader(resp.headers(), "Retry-After"), intHeader(resp.headers(), "X-Fogless-Retry-After-Jitter"));
            }
            return parsed;
        } catch (FoglessException fe) { throw fe; } catch (Exception e) { throw new FoglessException("SQL query failed", e); }
    }

    // History, Effects & DAS JSON-RPC 2.0 (/api/rpc)
    public JsonNode rpcCatalogue() { return getJson("/api/rpc", false); }
    public RpcResponse rpcCall(String method, Map<String, Object> params) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("jsonrpc", "2.0");
            payload.put("id", seq.getAndIncrement());
            payload.put("method", method);
            if (params != null && !params.isEmpty()) payload.put("params", params);
            HttpResponse<String> resp = send("POST", "/api/rpc", true, null, mapper.writeValueAsString(payload), "application/json");
            JsonNode parsed = parseJson(resp.body());
            RpcCredits credits = parseCredits(resp.headers());
            if (parsed != null && parsed.has("error") && !parsed.get("error").isNull()) {
                JsonNode err = parsed.get("error");
                throw FoglessException.mapRpcError(err.path("code").asInt(-32052), err.path("message").asText("Fogless RPC error"),
                    resp.statusCode(), err.get("data"), intHeader(resp.headers(), "Retry-After"), intHeader(resp.headers(), "X-Fogless-Retry-After-Jitter"));
            }
            return new RpcResponse(parsed != null ? parsed.get("result") : null, credits);
        } catch (FoglessException fe) { throw fe; } catch (Exception e) { throw new FoglessException("RPC call failed", e); }
    }

    public RpcBatchResponse rpcBatch(List<RpcBatchItem> items) {
        if (items == null || items.isEmpty() || items.size() > RPC_MAX_BATCH) {
            throw new FoglessException("JSON-RPC batch must contain between 1 and " + RPC_MAX_BATCH + " requests.", null, -32600, null);
        }
        try {
            ArrayNode arr = mapper.createArrayNode();
            for (RpcBatchItem item : items) {
                ObjectNode entry = mapper.createObjectNode();
                entry.put("jsonrpc", "2.0").put("id", seq.getAndIncrement()).put("method", item.method());
                if (item.params() != null && !item.params().isEmpty()) entry.set("params", mapper.valueToTree(item.params()));
                arr.add(entry);
            }
            HttpResponse<String> resp = send("POST", "/api/rpc", true, null, mapper.writeValueAsString(arr), "application/json");
            JsonNode parsed = parseJson(resp.body());
            return new RpcBatchResponse(parsed, parseCredits(resp.headers()));
        } catch (FoglessException fe) { throw fe; } catch (Exception e) { throw new FoglessException("RPC batch failed", e); }
    }

    // Convenience typed RPC helpers
    public RpcResponse getFreshness() { return rpcCall("fogless_getFreshness", null); }
    public RpcResponse getOverview() { return rpcCall("fogless_getOverview", null); }
    public RpcResponse getSignatureEffects(String signature) { return rpcCall("fogless_getSignatureEffects", Map.of("signature", signature)); }
    public RpcResponse getWalletSummary(String address) { return rpcCall("fogless_getWalletSummary", Map.of("address", address)); }
    public RpcResponse getFirstFunder(String address) { return rpcCall("fogless_getFirstFunder", Map.of("address", address)); }
    public RpcResponse getMintLaunch(String mint) { return rpcCall("fogless_getMintLaunch", Map.of("mint", mint)); }
    public RpcResponse getAsset(String id) { return rpcCall("getAsset", Map.of("id", id)); }

    // Streamable HTTP MCP 2026-07-28 (/mcp)
    public McpToolResult mcpCallTool(String name, Map<String, Object> arguments, boolean verify) {
        try {
            ObjectNode meta = mapper.createObjectNode();
            meta.put(VERSION_META, MCP_PROTOCOL_VERSION);
            meta.set(CLIENT_CAPS_META, mapper.createObjectNode());
            ObjectNode params = mapper.createObjectNode();
            params.put("name", name);
            params.set("arguments", mapper.valueToTree(arguments != null ? arguments : Map.of()));
            params.set("_meta", meta);
            ObjectNode payload = mapper.createObjectNode();
            payload.put("jsonrpc", "2.0").put("id", seq.getAndIncrement()).put("method", "tools/call").set("params", params);

            String path = defaultToolset != null && !defaultToolset.isBlank() && !"all".equals(defaultToolset)
                ? "/mcp?toolset=" + URLEncoder.encode(defaultToolset, StandardCharsets.UTF_8) : "/mcp";
            Map<String, String> hdrs = Map.of(
                "MCP-Protocol-Version", MCP_PROTOCOL_VERSION,
                "Mcp-Method", "tools/call",
                "Mcp-Name", name
            );
            HttpResponse<String> resp = send("POST", path, true, hdrs, mapper.writeValueAsString(payload), "application/json, text/event-stream");
            JsonNode parsed = parseJson(resp.body());
            McpSyncMeta sync = parseSync(resp.headers());
            McpRateLimit rate = parseRateLimit(resp.headers());
            if (parsed != null && parsed.has("error") && !parsed.get("error").isNull()) {
                JsonNode err = parsed.get("error");
                throw FoglessException.mapRpcError(err.path("code").asInt(-32052), err.path("message").asText("MCP error"),
                    resp.statusCode(), err.get("data"), rate != null ? rate.retryAfterSec() : null, rate != null ? rate.retryAfterJitterSec() : null);
            }
            JsonNode res = parsed != null ? parsed.get("result") : mapper.createObjectNode();
            JsonNode sc = res.get("structuredContent");
            boolean isError = res.path("isError").asBoolean(false);
            McpReceipt receipt = sc != null && sc.has("receipt") && sc.get("receipt").isObject()
                ? mapper.treeToValue(sc.get("receipt"), McpReceipt.class) : null;
            McpToolResult prelim = new McpToolResult(res.get("content"), sc, receipt, null, isError, sync, rate, res);
            Boolean verified = null;
            if (verify && !isError && receipt != null) {
                ReceiptKeyDocument kd = cachedKey;
                if (kd == null || !receipt.keyId().equals(kd.keyId())) {
                    kd = receiptKey();
                    cachedKey = kd;
                }
                verified = CanonicalJson.verifyToolResultReceipt(prelim, kd.publicKeyPem());
            }
            return new McpToolResult(res.get("content"), sc, receipt, verified, isError, sync, rate, res);
        } catch (FoglessException fe) { throw fe; } catch (Exception e) { throw new FoglessException("MCP call failed", e); }
    }

    private JsonNode parseJson(String text) {
        if (text == null || text.isBlank()) return null;
        try { return mapper.readTree(text); } catch (Exception e) { return null; }
    }
    private static String extractError(JsonNode parsed, int status) {
        if (parsed != null && parsed.isObject()) {
            if (parsed.has("message") && parsed.get("message").isTextual()) return parsed.get("message").asText();
            if (parsed.has("error") && parsed.get("error").isTextual()) return parsed.get("error").asText();
            if (parsed.has("error") && parsed.get("error").isObject() && parsed.get("error").has("message")) {
                return parsed.get("error").get("message").asText();
            }
        }
        return "Fogless HTTP " + status;
    }
    private static Long longHeader(HttpHeaders h, String name) {
        return h.firstValue(name).map(s -> { try { return Long.parseLong(s.trim()); } catch (Exception e) { return null; } }).orElse(null);
    }
    private static Integer intHeader(HttpHeaders h, String name) {
        Long v = longHeader(h, name);
        return v != null ? v.intValue() : null;
    }
    private static RpcCredits parseCredits(HttpHeaders h) {
        Long cost = longHeader(h, "X-Fogless-Credits-Cost");
        Long rem = longHeader(h, "X-Fogless-Credits-Remaining");
        Long lim = longHeader(h, "X-Fogless-Credits-Limit");
        String rst = h.firstValue("X-Fogless-Credits-Reset").orElse(null);
        return (cost == null && rem == null && lim == null && rst == null) ? null : new RpcCredits(cost, rem, lim, rst);
    }
    private static McpSyncMeta parseSync(HttpHeaders h) {
        String state = h.firstValue("X-Fogless-Sync-State").orElse(null);
        Long tip = longHeader(h, "X-Fogless-Tip-Slot");
        Long idx = longHeader(h, "X-Fogless-Indexed-Slot");
        if (state == null && tip == null && idx == null) return null;
        Boolean est = h.firstValue("X-Fogless-Sync-Estimated").map("true"::equalsIgnoreCase).orElse(null);
        return new McpSyncMeta(state, longHeader(h, "X-Fogless-Sync-Updated-At"), tip, idx,
            longHeader(h, "X-Fogless-Lag-Slots"), longHeader(h, "X-Fogless-Slots-To-Sync"), est);
    }
    private static McpRateLimit parseRateLimit(HttpHeaders h) {
        Long lim = longHeader(h, "RateLimit-Limit");
        Long rem = longHeader(h, "RateLimit-Remaining");
        String tier = h.firstValue("X-Fogless-Tier").orElse(null);
        Integer retry = intHeader(h, "Retry-After");
        if (lim == null && rem == null && tier == null && retry == null) return null;
        return new McpRateLimit(lim, rem, longHeader(h, "RateLimit-Reset"), longHeader(h, "X-RateLimit-Limit-Hour"),
            longHeader(h, "X-RateLimit-Remaining-Hour"), tier, longHeader(h, "X-Fogless-Multiplier"),
            retry, intHeader(h, "X-Fogless-Retry-After-Jitter"));
    }
}
