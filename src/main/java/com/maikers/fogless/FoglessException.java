package com.maikers.fogless;

import com.fasterxml.jackson.databind.JsonNode;

public class FoglessException extends RuntimeException {
    private final Integer status;
    private final Integer code;
    private final JsonNode data;

    public FoglessException(String message, Integer status, Integer code, JsonNode data) {
        super(message);
        this.status = status;
        this.code = code;
        this.data = data;
    }

    public FoglessException(String message, Throwable cause) {
        super(message, cause);
        this.status = null;
        this.code = null;
        this.data = null;
    }

    public Integer getStatus() { return status; }
    public Integer getCode() { return code; }
    public JsonNode getData() { return data; }

    public static final class AuthException extends FoglessException {
        public AuthException(String message, Integer status, Integer code, JsonNode data) {
            super(message, status, code, data);
        }
    }

    public static final class TierException extends FoglessException {
        private final String requiredTier;
        public TierException(String message, Integer status, Integer code, JsonNode data) {
            super(message, status, code, data);
            this.requiredTier = data != null && data.has("requiredTier") ? data.get("requiredTier").asText() : null;
        }
        public String getRequiredTier() { return requiredTier; }
    }

    public static final class RateLimitException extends FoglessException {
        private final Integer retryAfterSec;
        private final Integer retryAfterJitterSec;
        public RateLimitException(String message, Integer status, Integer code, JsonNode data, Integer retryAfterSec, Integer retryAfterJitterSec) {
            super(message, status, code, data);
            this.retryAfterSec = retryAfterSec;
            this.retryAfterJitterSec = retryAfterJitterSec;
        }
        public Integer getRetryAfterSec() { return retryAfterSec; }
        public Integer getRetryAfterJitterSec() { return retryAfterJitterSec; }
    }

    public static final class MethodNotSupportedException extends FoglessException {
        private final String hint;
        private final boolean notValidatorRpc;
        public MethodNotSupportedException(String message, Integer status, Integer code, JsonNode data) {
            super(message, status, code, data);
            this.hint = data != null && data.has("hint") ? data.get("hint").asText() : null;
            this.notValidatorRpc = data != null && data.has("notValidatorRpc") && data.get("notValidatorRpc").asBoolean();
        }
        public String getHint() { return hint; }
        public boolean isNotValidatorRpc() { return notValidatorRpc; }
    }

    public static final class TimeoutException extends FoglessException {
        public TimeoutException(String message, Integer status, Integer code, JsonNode data) {
            super(message, status, code, data);
        }
    }

    static FoglessException mapRpcError(int code, String message, Integer status, JsonNode data, Integer retrySec, Integer jitterSec) {
        if (code == -32001 || Integer.valueOf(401).equals(status)) {
            return new AuthException(message, status != null ? status : 401, code, data);
        }
        if (code == -32004 || Integer.valueOf(403).equals(status)) {
            return new TierException(message, status != null ? status : 403, code, data);
        }
        if (code == -32029 || Integer.valueOf(429).equals(status)) {
            return new RateLimitException(message, status != null ? status : 429, code, data, retrySec, jitterSec);
        }
        if (code == -32601) {
            return new MethodNotSupportedException(message, status, code, data);
        }
        if (code == -32054 || Integer.valueOf(504).equals(status)) {
            return new TimeoutException(message, status != null ? status : 504, code, data);
        }
        return new FoglessException(message, status, code, data);
    }
}
