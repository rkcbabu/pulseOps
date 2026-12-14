package com.pulseops.probe;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.InetSocketAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProbeExecutionServiceTest {

    @Mock
    private ProbeRunRepository repo;

    @Mock
    private FailureSnapshotService failureService;

    private SimpleMeterRegistry meterRegistry;
    private ProbeExecutionService service;
    private HttpServer server;

    @BeforeEach
    void setUp() throws Exception {
        meterRegistry = new SimpleMeterRegistry();
        service = new ProbeExecutionService(2000, repo, failureService, meterRegistry);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.createContext("/fail", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void executeHealthyProbePersistsAndRecordsMetrics() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/ok";

        ProbeResult result = service.execute(url, 2000);

        assertThat(result.healthy()).isTrue();
        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(result.error()).isNull();
        verify(repo).save(any(ProbeRunEntity.class));
        verify(failureService, never()).recordFailure(anyString(), anyInt(), anyString());
        assertThat(meterRegistry.get("pulseops.probes.total").tag("healthy", "true").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void executeUnhealthyProbeCapturesSnapshotAndPropagatesExceptionForCircuitBreaker() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/fail";
        when(failureService.recordFailure(eq(url), eq(0), anyString())).thenReturn("failures/test.json");

        assertThatThrownBy(() -> service.execute(url, 2000))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("HTTP 503");

        verify(failureService).recordFailure(eq(url), eq(0), anyString());
        verify(repo).save(any(ProbeRunEntity.class));
        assertThat(meterRegistry.get("pulseops.probes.total").tag("healthy", "false").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void fallbackProbeReturnsFailFastResult() {
        ProbeResult result = service.fallbackProbe(
                "https://example.com/health",
                2000,
                new RuntimeException("CircuitBreaker 'probeTarget' is OPEN"));

        assertThat(result.healthy()).isFalse();
        assertThat(result.statusCode()).isZero();
        assertThat(result.error()).startsWith("FALLBACK: RuntimeException:");
    }
}
