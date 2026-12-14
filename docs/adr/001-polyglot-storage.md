# ADR-001: Polyglot Persistence (PostgreSQL + Redis + MinIO S3)
- **Status:** Accepted
- **Context:** PulseOps stores probe history, deduplicates rapid failure alerts, and archives JSON failure snapshots.
- **Decision:** Use PostgreSQL (`PVC`) for structured probe history, Redis (`64mb` LRU) for 60s alert cooldowns + queue, and MinIO (`S3 API`) for failure snapshots.
- **Tradeoffs / Consequences:**
  - Why not put everything in PostgreSQL? High-frequency 60s alert cooldowns create heavy UPDATE/DELETE churn (VACUUM overhead) that degrades relational performance, while storing large JSON failure snapshots bloats PostgreSQL tables and PVC costs. Redis handles ephemeral TTL state in-memory, and MinIO provides cheap, scalable object storage for blobs.
  - Operational cost: 3 stateful data services to deploy, monitor, and back up in Kubernetes vs. 1.
  - Eventual consistency: No cross-store transactions between PostgreSQL and MinIO, requiring tolerant reads if a snapshot upload fails.
