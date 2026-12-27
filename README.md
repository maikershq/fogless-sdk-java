# Fogless Java / JVM SDK (`com.maikers.fogless:fogless-sdk-java`)

[![CI](https://github.com/maikershq/fogless-sdk-java/actions/workflows/ci.yml/badge.svg)](https://github.com/maikershq/fogless-sdk-java/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-E8B84A.svg?style=flat-square)](./LICENSE)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ED8B00.svg?style=flat-square)](https://openjdk.org/)

Official Java 17+ / Kotlin JVM SDK for [Fogless](https://fogless.xyz) by Maikers.
Uses JDK 17 stdlib `java.net.http.HttpClient` and native JCA `Ed25519` (`java.security.Signature`) with Jackson as the sole runtime dependency.

> **Scope note:** Fogless `/api/rpc` is a read-only Solana History, Effects & DAS API, not a validator RPC. Methods such as `sendTransaction` and `getAccountInfo` throw `FoglessException.MethodNotSupportedException` (`-32601`) with replacement hints.

## Install (Gradle / JitPack)

```kotlin
repositories {
    mavenCentral()
    maven("https://jitpack.io")
}

dependencies {
    implementation("com.github.maikershq:fogless-sdk-java:v0.1.0")
}
```

Works seamlessly in Java 17+, Kotlin, Spring Boot, and Android/JVM services.

## Quickstart

```java
import com.maikers.fogless.FoglessClient;
import com.maikers.fogless.FoglessModels.*;
import java.util.Map;

FoglessClient client = FoglessClient.fromEnv(); // reads FOGLESS_API_KEY

// Public endpoint (no key required)
System.out.println(client.health());

// History & DAS JSON-RPC (/api/rpc)
RpcResponse fresh = client.getFreshness();
System.out.println(fresh.result() + " credits=" + fresh.credits());

// Streamable HTTP MCP 2026-07-28 with Ed25519 receipt verification
McpToolResult price = client.mcpCallTool(
    "price_check",
    Map.of("mint", "So11111111111111111111111111111111111111112"),
    true
);
System.out.println("verified=" + price.receiptVerified() + " sync=" + price.sync());
```

## Official Fogless SDKs

| Language | Repository |
| --- | --- |
| TypeScript / JS | [maikershq/fogless-sdk-ts](https://github.com/maikershq/fogless-sdk-ts) |
| Python | [maikershq/fogless-sdk-python](https://github.com/maikershq/fogless-sdk-python) |
| Go | [maikershq/fogless-sdk-go](https://github.com/maikershq/fogless-sdk-go) |
| Rust | [maikershq/fogless-sdk-rust](https://github.com/maikershq/fogless-sdk-rust) |
| Java / JVM | [maikershq/fogless-sdk-java](https://github.com/maikershq/fogless-sdk-java) |
| Swift | [maikershq/fogless-sdk-swift](https://github.com/maikershq/fogless-sdk-swift) |
| Ruby | [maikershq/fogless-sdk-ruby](https://github.com/maikershq/fogless-sdk-ruby) |

## Verification

```bash
gradle test
```

See [docs/index.md](./docs/index.md) and [docs.maikers.com/sdk/fogless](https://docs.maikers.com/sdk/fogless).

## License

MIT. See [LICENSE](./LICENSE).
