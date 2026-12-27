package com.maikers.fogless;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

public final class FoglessModels {
    private FoglessModels() {}

    public record RpcCredits(Long cost, Long remaining, Long limit, String resetAt) {}

    public record RpcResponse(JsonNode result, RpcCredits credits) {}

    public record RpcBatchItem(String method, Map<String, Object> params) {
        public RpcBatchItem(String method) {
            this(method, null);
        }
    }

    public record RpcBatchResponse(JsonNode results, RpcCredits credits) {}

    public record McpSyncMeta(
        String state,
        Long updatedAt,
        Long tipSlot,
        Long indexedSlot,
        Long lagSlots,
        Long slotsToSync,
        Boolean estimated
    ) {}

    public record McpRateLimit(
        Long limit,
        Long remaining,
        Long resetSec,
        Long hourLimit,
        Long hourRemaining,
        String tier,
        Long multiplier,
        Integer retryAfterSec,
        Integer retryAfterJitterSec
    ) {}

    public record McpReceipt(
        int v,
        String alg,
        String keyId,
        String tool,
        String argsHash,
        Long slotWatermark,
        String coverageHash,
        String resultSha256,
        String issuedAt,
        String sig
    ) {}

    public record ReceiptKeyDocument(
        String issuer,
        String format,
        String alg,
        String keyId,
        boolean ephemeral,
        String publicKeyPem,
        JsonNode publicKeyJwk
    ) {}

    public record McpToolResult(
        JsonNode content,
        JsonNode structuredContent,
        McpReceipt receipt,
        Boolean receiptVerified,
        boolean isError,
        McpSyncMeta sync,
        McpRateLimit rateLimit,
        JsonNode raw
    ) {}

    public record SqlQueryParams(String sql, Long from, Long to) {
        public SqlQueryParams(String sql) {
            this(sql, null, null);
        }
    }

    public record BatchList(List<RpcBatchItem> items) {}
}
