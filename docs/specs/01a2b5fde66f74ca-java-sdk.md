---
id: 01a2b5fde66f74ca
date: 2026-12-27
type: spec
status: accepted
---

# Fogless Java / JVM SDK (`com.maikers.fogless:fogless-sdk-java`)

## Problem and Goal

Enterprise Java and Kotlin developers need a lightweight JDK 17+ client covering Fogless `/api/rpc`, MCP `2026-07-28`, `/api/encoded/sql`, public REST endpoints, and native JCA Ed25519 receipt verification.

### Diagram: Fogless Java SDK Architecture

![Fogless Java SDK Architecture](./diagrams/01a2b5fde66f74ca/architecture.svg)

This diagram shows how `FoglessClient` routes requests over JDK 17 `HttpClient` and verifies Ed25519 MCP receipts via standard JCA `Signature.getInstance("Ed25519")`.

- Main entities: `FoglessClient` exposes builder configuration, RPC/batch/MCP/SQL/public endpoints; `FoglessModels` provides Java 17 records; `CanonicalJson` handles canonical JSON and Ed25519 verification; `FoglessException` maps error codes into typed subclasses.
- References: [FoglessClient](../../src/main/java/com/maikers/fogless/FoglessClient.java), [CanonicalJson](../../src/main/java/com/maikers/fogless/CanonicalJson.java), [tests](../../src/test/java/com/maikers/fogless/FoglessClientTest.java).
