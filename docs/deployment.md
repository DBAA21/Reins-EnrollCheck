# Deployment (intended shape)

EnrollCheck is **not deployed** during the course. After the course it may run as a non-commercial test deployment on
the public internet, on AWS, with synthetic data only (D19). This page describes the intended shape so nobody designs
against it by accident. It contains no infrastructure code. The rules that keep the move cheap are in CLAUDE.md
("Deployment readiness") and docs/requirements.md Section 13 (DR-01 to DR-18).

## Target shape on AWS

```mermaid
flowchart LR
    U["Browser"] -->|HTTPS| LB["Load balancer<br/>terminates HTTPS"]
    LB -->|HTTP + X-Forwarded-*| APP["App container<br/>(ECS on Fargate)<br/>one instance"]
    APP --> RDS[("PostgreSQL<br/>Amazon RDS")]
    APP --> S3[("Uploaded files<br/>S3 via an S3 FileStore")]
    APP --> NEO[("Neo4j<br/>managed service or EC2")]
    APP --> LLM["Model providers<br/>through LlmClient"]
    APP --> MAIL["Managed email service<br/>through the Notifier"]
    APP -.-> SM["Secrets manager<br/>environment variables"]
    APP -.-> KMS["Key management service<br/>through EncryptionService"]
```

| Part | Intended service | How the app reaches it |
| --- | --- | --- |
| App | One container on a managed container service (for example ECS on Fargate), behind a load balancer that terminates HTTPS | The image from the multi-stage Dockerfile (DR-05), prod profile (DR-01), X-Forwarded headers honored, Secure cookies, HSTS and CSP (DR-08), health checks (DR-04) |
| Application data | PostgreSQL on Amazon RDS | `POSTGRES_URL`, `POSTGRES_USER`, `POSTGRES_PASSWORD`; Flyway migrations at start (DS-01) |
| Uploaded files | S3 | An S3 implementation of `FileStore` (DS-07), chosen by configuration |
| Knowledge and graph | A managed Neo4j service, or Neo4j run on EC2 | `NEO4J_URI`, `NEO4J_USER`, `NEO4J_PASSWORD` |
| Secrets | A secrets manager, injected as environment variables | The app reads only environment variables |
| Encryption keys | A key management service | A cloud implementation of `EncryptionService` (DR-09) |
| Outbound email | A managed email service | A real `Notifier` (DR-10); v1 only writes to the outbox |
| Models | The platform default model and organizations' own connections | `LlmClient` adapters (LM-01 to LM-09) |
| Logs | The container service's log collection | JSON on stdout with requestId and orgId (DR-07) |

## What must still be added at deploy time

- An S3 `FileStore`.
- A cloud `EncryptionService` (key management service).
- A real `Notifier` on a managed email service.
- Backups for PostgreSQL, Neo4j and S3, with one tested restore (DS-06).
- Basic monitoring: health checks, error-rate and latency alarms, LLM spend per organization (DR-15).

The test deployment holds **synthetic data only**. Real personal data stays out of scope.

## Open item: more than one instance

Keep the app at **one instance**. A second instance would need:

- live updates (server-sent events) routed to the instance that runs the review, or shared through a message bus;
- review sessions (the Akka cluster singleton and its session actors) routed to the right instance.

Sign-in sessions (DR-03), pending approvals (DR-11) and review status already live in PostgreSQL, so those parts
would not block it. Autoscaling and running several instances are out of scope for the course (requirements
Section 18).
