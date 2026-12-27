---
date: 2026-12-27
type: success
status: validated
related_specs:
  - ../specs/01a2b5fde66f74ca-java-sdk.md
evidence_links:
  - ../../src/test/java/com/maikers/fogless/FoglessClientTest.java
---

# Initial Release of `fogless-sdk-java` (`v0.1.0`)

## Context

Java and Kotlin JVM services needed a minimal-dependency Fogless SDK without BouncyCastle or Netty bloat.

## What Worked

- JDK 17 built-in `HttpClient` and JCA `Ed25519` kept runtime dependencies down to Jackson alone while verifying the cross-language Fogless receipt test vector.
