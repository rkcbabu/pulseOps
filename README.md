# PulseOps — Cloud-Native Synthetic Monitoring & Reliability Platform

[![CI](https://github.com/rkcbabu/pulseOps/actions/workflows/ci.yml/badge.svg)](https://github.com/rkcbabu/pulseOps/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](./LICENSE)

**PulseOps** is a production-oriented **Synthetic Monitoring, SLA & Incident Response** platform built with **Java 21 + Spring Boot 3**, designed for **local `kind` development (`amd64`)** and **constrained OCI `k3s` production (`arm64`)**. It actively probes live HTTP/HTTPS services, records latency and health history, captures failure snapshots to S3-compatible object storage, deduplicates alert storms, and exposes full-stack RED metrics and distributed traces.

---

## Architecture

```mermaid
flowchart LR
    Client["Client / Ingress / Cloudflare"] --> Controller["ProbeController\n(Spring Web + Validation)"]
    Controller --> Exec["ProbeExecutionService\n(Resilience4j CircuitBreaker + Bulkhead)"]
    Exec -- "Bounded HTTP/TLS Probe" --> Target["Live Targets\n(learnings, OCI services)"]
    Exec -- "Save ProbeRun" --> PG[("PostgreSQL\n(PVC History)")]
    Exec -- "Failure Snapshot JSON" --> S3[("MinIO\n(AWS S3 SDK)")]
    Exec -- "60s Cooldown + Alert Queue" --> Redis[("Redis\n(64MB LRU)")]
    Exec -- "RED Metrics" --> Prom["Prometheus"] --> Graf["Grafana"]
    Exec -- "OTLP Traces" --> Jaeger["Jaeger"]
```

---

## Core Engineering Highlights

* **Hardened Multi-Stage Containers:** Built with Maven + `eclipse-temurin:21-jre-alpine` (`>900 MB → 239 MB`), non-root `appuser`, Docker `HEALTHCHECK`, cgroup-aware JVM memory ergonomics (`-XX:MaxRAMPercentage=75.0`), and `exec`-based `SIGTERM` graceful shutdown.
* **Kubernetes-Native Lifecycle:** `startupProbe` (105s boot window), `readinessProbe`, `livenessProbe`, `RollingUpdate` (`maxSurge: 1`, `maxUnavailable: 0`), and `terminationGracePeriodSeconds: 25`.
* **Polyglot Persistence:** PostgreSQL (`PersistentVolumeClaim`) for durable probe history, Redis (`SET NX EX` 60s TTL) for alert deduplication and queuing, and MinIO (`software.amazon.awssdk:s3`) for failure snapshots.
* **Resilience & Backpressure:** Separate AOP-proxied `ProbeExecutionService` with `Resilience4j` `@CircuitBreaker` (`OPEN` / `HALF_OPEN` / `CLOSED` fail-fast fallback) and `@Bulkhead` (`maxConcurrentCalls: 5`).
* **Observability:** Custom Micrometer Prometheus counters/timers (`pulseops_probes_total`, `pulseops_probes_duration_seconds`), pre-provisioned Grafana datasource, and OpenTelemetry OTLP distributed tracing to Jaeger.
* **Infrastructure as Code:** Kustomize `dev` and `oci-prod` overlays sharing a common base, a versioned Helm chart (`infra/helm/probe-service`), and a Terraform `ResourceQuota` module (`infra/terraform`).

---

## API & Actuator Endpoints

| Method & Path | Purpose |
| :--- | :--- |
| `GET /api/probes/check` | Probe the configured default target (`PULSEOPS_DEFAULT_TARGET`) |
| `POST /api/probes/run` | Probe a custom `{ "url": "...", "timeoutMs": 3000 }` target |
| `GET /api/probes/history` | Return the latest 20 probe runs from PostgreSQL |
| `GET /actuator/health/readiness` | Kubernetes readiness probe |
| `GET /actuator/health/liveness` | Kubernetes liveness & startup probe |
| `GET /actuator/prometheus` | Prometheus scrape endpoint (RED + JVM metrics) |
| `GET /actuator/circuitbreakers` | Live Resilience4j circuit breaker state & failure rates |

---

## Quickstart

### 1. Local Development (`kind` + Kustomize)
```bash
# Build & load image into kind
cd services/probe-service
docker build -t pulseops/probe:v5 .
kind load docker-image pulseops/probe:v5 --name pulseops-dev

# Deploy data layer, app overlay, and observability stack
cd ../..
kubectl apply -f infra/k8s/data/
kubectl apply -k infra/k8s/overlays/dev
kubectl apply -f infra/k8s/obs/
kubectl rollout status deployment/probe-service
```

### 2. OCI ARM64 Production (`k3s` + `docker buildx`)
```bash
# Cross-compile linux/arm64 & transfer to OCI VM
cd services/probe-service
docker buildx build --platform linux/arm64 -t docker.io/pulseops/probe:v5-arm64 --output type=docker,dest=probe-v5-arm64.tar .
scp -i "<PATH_TO_SSH_KEY>" ./probe-v5-arm64.tar ubuntu@<OCI_VM_IP>:/tmp/probe-v5-arm64.tar
```
```bash
# Import into OCI k3s & apply production manifests
sudo k3s ctr images import /tmp/probe-v5-arm64.tar
kubectl apply -f /tmp/oci-prod/data.yaml
kubectl apply -f /tmp/oci-prod/probe-app.yaml
kubectl rollout status deployment/probe-service -n pulseops
```

---

## Production War Stories & Lessons Learned

* **`62.297s` `startupProbe` `CrashLoopBackOff` on Constrained ARM64:** Adding Resilience4j + Spring AOP pushed JVM cold-start 2.3s past the initial 60s (`20 × 3s`) startup probe window on a 2 vCPU OCI ARM64 node. Because `RollingUpdate` enforced `maxUnavailable: 0`, the existing healthy pod kept serving traffic with zero downtime while the new pod failed readiness; standardized `~1.7×` boot headroom (`failureThreshold: 35`, 105s) in [ADR-002](./docs/adr/002-oci-arm64-k3s-deployment.md).
* **Resilience4j AOP Aspect-Ordering Bug:** Placing a `fallbackMethod` on the inner `@Bulkhead` swallowed exceptions before the outer `@CircuitBreaker` could record `failedCalls` and transition to `OPEN`. Resolved by keeping the fallback exclusively on the outer `@CircuitBreaker` so failures propagate through the circuit breaker state machine before failing fast.

---

## Architecture Decision Records (ADRs)

* [ADR-001: Polyglot Persistence (PostgreSQL + Redis + MinIO S3)](./docs/adr/001-polyglot-storage.md)
* [ADR-002: Lightweight k3s (`--disable=traefik`) on Constrained OCI ARM64](./docs/adr/002-oci-arm64-k3s-deployment.md)

---

## Repository Layout

```text
pulseOps/
├── services/probe-service/        # Java 21 + Spring Boot 3 synthetic probing service
├── infra/
│   ├── k8s/
│   │   ├── base/                  # Shared ConfigMap, Deployment, Service, Kustomization
│   │   ├── overlays/dev/          # Local kind overlay (dev Secret + NGINX Ingress)
│   │   ├── overlays/oci-prod/     # OCI ARM64 k3s overlay (NodePort 30880, 1 replica)
│   │   ├── data/                  # PostgreSQL (PVC), Redis, MinIO manifests
│   │   ├── obs/                   # Prometheus, Grafana, Jaeger manifests
│   │   └── oci-prod/              # Self-contained OCI k3s deployment manifests
│   ├── helm/probe-service/        # Versioned Helm chart
│   └── terraform/                 # Namespace + ResourceQuota IaC
├── .github/workflows/ci.yml       # Maven test, Docker build, Kustomize & Helm lint CI
├── docs/adr/                      # Architecture Decision Records
└── LICENSE                        # MIT License
```
