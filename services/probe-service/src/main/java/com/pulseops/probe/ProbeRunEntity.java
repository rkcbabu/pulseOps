package com.pulseops.probe;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "probe_runs")
public class ProbeRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String url;

    @Column(nullable = false)
    private boolean healthy;

    @Column(nullable = false)
    private int statusCode;

    @Column(nullable = false)
    private long latencyMs;

    @Column(length = 500)
    private String error;

    private String snapshotKey;

    @Column(nullable = false)
    private Instant checkedAt;

    protected ProbeRunEntity() {}

    public ProbeRunEntity(String url, boolean healthy, int statusCode, long latencyMs,
                          String error, String snapshotKey, Instant checkedAt) {
        this.url = url;
        this.healthy = healthy;
        this.statusCode = statusCode;
        this.latencyMs = latencyMs;
        this.error = error;
        this.snapshotKey = snapshotKey;
        this.checkedAt = checkedAt;
    }

    public Long getId() { return id; }
    public String getUrl() { return url; }
    public boolean isHealthy() { return healthy; }
    public int getStatusCode() { return statusCode; }
    public long getLatencyMs() { return latencyMs; }
    public String getError() { return error; }
    public String getSnapshotKey() { return snapshotKey; }
    public Instant getCheckedAt() { return checkedAt; }
}