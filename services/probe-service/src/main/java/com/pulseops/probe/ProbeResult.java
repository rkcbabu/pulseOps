package com.pulseops.probe;

import java.time.Instant;

public record ProbeResult(
        String url,
        boolean healthy,
        int statusCode,
        long latencyMs,
        String error,
        Instant checkedAt) {
}