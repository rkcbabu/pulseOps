package com.pulseops.probe;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

@Service
public class ProbeExecutionService {

    private static final Logger log = LoggerFactory.getLogger(ProbeExecutionService.class);

    private final HttpClient httpClient;
    private final ProbeRunRepository repo;
    private final FailureSnapshotService failureService;
    private final MeterRegistry meterRegistry;

    public ProbeExecutionService(
            @Value("${pulseops.timeout-ms:3000}") int defaultTimeoutMs,
            ProbeRunRepository repo,
            FailureSnapshotService failureService,
            MeterRegistry meterRegistry) {
        this.repo = repo;
        this.failureService = failureService;
        this.meterRegistry = meterRegistry;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(defaultTimeoutMs))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @CircuitBreaker(name = "probeTarget", fallbackMethod = "fallbackProbe")
    @Bulkhead(name = "probeBulkhead")
    public ProbeResult execute(String targetUrl, int timeoutMs) {
        long startNs = System.nanoTime();
        Instant now = Instant.now();
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(targetUrl))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .GET()
                    .build();

            HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
            long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
            boolean healthy = resp.statusCode() >= 200 && resp.statusCode() < 400;

            if (!healthy) {
                throw new RuntimeException("HTTP " + resp.statusCode());
            }

            repo.save(new ProbeRunEntity(targetUrl, true, resp.statusCode(), latencyMs, null, null, now));
            meterRegistry.counter("pulseops.probes.total", "healthy", "true").increment();
            meterRegistry.timer("pulseops.probes.duration", "healthy", "true").record(latencyMs, TimeUnit.MILLISECONDS);
            log.info("Probe url={} status={} healthy=true latencyMs={}", targetUrl, resp.statusCode(), latencyMs);
            return new ProbeResult(targetUrl, true, resp.statusCode(), latencyMs, null, now);
        } catch (Exception ex) {
            long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
            String message = ex.getClass().getSimpleName() + (ex.getMessage() != null ? ": " + ex.getMessage() : "");
            String snapshotKey = failureService.recordFailure(targetUrl, 0, message);
            repo.save(new ProbeRunEntity(targetUrl, false, 0, latencyMs, message, snapshotKey, now));
            meterRegistry.counter("pulseops.probes.total", "healthy", "false").increment();
            meterRegistry.timer("pulseops.probes.duration", "healthy", "false").record(latencyMs,
                    TimeUnit.MILLISECONDS);
            log.warn("Probe failed url={} latencyMs={} error={}", targetUrl, latencyMs, message);
            throw new RuntimeException(message, ex);
        }
    }

    public ProbeResult fallbackProbe(String targetUrl, int timeoutMs, Throwable t) {
        String reason = t.getClass().getSimpleName() + ": " + (t.getMessage() != null ? t.getMessage() : "Rejected");
        log.warn("Resilience fallback triggered url={} reason={}", targetUrl, reason);
        return new ProbeResult(targetUrl, false, 0, 0, "FALLBACK: " + reason, Instant.now());
    }
}