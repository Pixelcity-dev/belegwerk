# 0001: One Java backend instead of a Rust API plus a Java validator service

- Status: accepted
- Date: 2026-12-12

## Context

The brief proposed a Rust API and worker with a separate Java 21 HTTP service that wraps the KoSIT
validator, Mustangproject and veraPDF. The official validator and the only mature open-source
ZUGFeRD library are Java. A CLI that validates still needs the JVM.

## Decision

Build a single Java service (Java 25 LTS, Javalin, JDBC with HikariCP, Flyway, PostgreSQL 16).
KoSIT, Mustangproject and veraPDF run in-process. The same jar is the CLI (`belegwerk validate ...`).

## Consequences

- One toolchain, one image, one dependency audit, no network hop per validation.
- The CLI validates offline without a running server.
- Brief items tied to Rust (crates layout, sqlx, utoipa, cargo-deny) do not apply. The OpenAPI
  document is written by hand in `server/src/main/resources/openapi.yaml`.
- The JVM uses more memory than a Rust binary would (about 300 to 500 MB with validator caches).
