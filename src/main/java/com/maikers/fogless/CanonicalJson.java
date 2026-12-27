package com.maikers.fogless;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

/**
 * Deterministic sorted-key JSON canonicalizer and Java 17 stdlib Ed25519 receipt verifier.
 */
public final class CanonicalJson {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CanonicalJson() {}

    public static String serialize(JsonNode node) {
        if (node == null || node.isNull()) return "null";
        if (node.isBoolean()) return node.asBoolean() ? "true" : "false";
        if (node.isNumber()) return node.numberValue().toString();
        if (node.isTextual()) {
            try {
                return MAPPER.writeValueAsString(node.asText());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        if (node.isArray()) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < node.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(serialize(node.get(i)));
            }
            return sb.append(']').toString();
        }
        if (node.isObject()) {
            List<String> keys = new ArrayList<>();
            node.fieldNames().forEachRemaining(keys::add);
            Collections.sort(keys);
            StringBuilder sb = new StringBuilder("{");
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) sb.append(',');
                String k = keys.get(i);
                try {
                    sb.append(MAPPER.writeValueAsString(k));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                sb.append(':').append(serialize(node.get(k)));
            }
            return sb.append('}').toString();
        }
        return node.toString();
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean verifyReceipt(FoglessModels.McpReceipt receipt, String publicKeyPem) {
        try {
            if (receipt == null || receipt.v() != 1 || !"Ed25519".equals(receipt.alg()) || receipt.sig() == null) {
                return false;
            }
            String cleanPem = publicKeyPem
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s+", "");
            byte[] spkiDer = Base64.getDecoder().decode(cleanPem);
            PublicKey pubKey = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(spkiDer));

            ObjectNode body = MAPPER.createObjectNode();
            body.put("v", receipt.v());
            body.put("alg", receipt.alg());
            body.put("keyId", receipt.keyId());
            body.put("tool", receipt.tool());
            body.put("argsHash", receipt.argsHash());
            if (receipt.slotWatermark() != null) body.put("slotWatermark", receipt.slotWatermark());
            else body.putNull("slotWatermark");
            if (receipt.coverageHash() != null) body.put("coverageHash", receipt.coverageHash());
            else body.putNull("coverageHash");
            body.put("resultSha256", receipt.resultSha256());
            body.put("issuedAt", receipt.issuedAt());

            byte[] payload = serialize(body).getBytes(StandardCharsets.UTF_8);
            byte[] sigBytes = Base64.getUrlDecoder().decode(receipt.sig());
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(pubKey);
            verifier.update(payload);
            return verifier.verify(sigBytes);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean verifyToolResultReceipt(FoglessModels.McpToolResult result, String publicKeyPem) {
        if (result == null || result.isError() || result.receipt() == null || result.structuredContent() == null) {
            return false;
        }
        if (!verifyReceipt(result.receipt(), publicKeyPem)) return false;
        if (!result.structuredContent().isObject()) return false;
        ObjectNode scClean = ((ObjectNode) result.structuredContent()).deepCopy();
        scClean.remove("receipt");
        ObjectNode combined = MAPPER.createObjectNode();
        combined.set("content", result.content());
        combined.set("structuredContent", scClean);
        String expected = sha256Hex(serialize(combined).getBytes(StandardCharsets.UTF_8));
        return expected.equals(result.receipt().resultSha256());
    }
}
