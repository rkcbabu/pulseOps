# ADR-002: Lightweight k3s (--disable=traefik) on Constrained OCI ARM64
- **Status:** Accepted
- **Context:** OCI VM (`oci-hybrid-node`, 2 vCPU ARM64, ~7.8 GiB available RAM) already runs `npm-master` on ports 80/443 alongside Docker services.
- **Decision:** Install `k3s` with `--disable=traefik`, expose `probe-service` via `NodePort 30880`, tune JVM with `-XX:MaxRAMPercentage=75.0`, and set `startupProbe` to 105s (`35 * 3s`).
- **Tradeoffs / Consequences:**
  - **Why `--disable=traefik` and `startupProbe` 105s?** Disabling Traefik prevents port 80/443 conflicts with the existing `npm-master` reverse proxy and saves RAM. With Resilience4j and AOP added, Spring Boot startup exceeded the default 60s (`20 * 3s`) threshold and triggered premature `SIGTERM` restarts, so `failureThreshold` was increased to 35 (105s).
  - **Port exposure tradeoff:** Using `NodePort 30880` requires explicit reverse-proxy routing in `npm-master` rather than automatic Kubernetes Ingress discovery.
  - **Resource contention:** Running `k3s` alongside standalone Docker containers on 2 vCPU / ~7.8 GiB RAM leaves tight headroom during JVM startup spikes (`MaxRAMPercentage=75.0`).
