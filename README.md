# watchtower15-java

The WatchTower15 SDK for Java: the public API client, the ingest publishers for metrics and logs, a metrics aggregator, a Logback
appender, a Log4j 2 appender, a Micrometer registry and a Spring Boot starter.

**Requires Java 17 or later.** Tested on Java 17, 21 and 25.

## Artifacts

All artifacts share one version, group `com.watchtower15`, and are published on Maven Central:

| Artifact | What it is |
|---|---|
| `watchtower15-java` | The core: the API client, ingest publishers, aggregator and log shipper. Depends on `jackson-core` and JSpecify only |
| `watchtower15-logback` | A Logback appender that ships log lines to WatchTower15 |
| `watchtower15-log4j2` | A Log4j 2 appender that ships log lines to WatchTower15 |
| `watchtower15-micrometer` | A Micrometer registry that publishes meters to WatchTower15 |
| `watchtower15-spring-boot-starter` | Spring Boot auto-configuration for all of the above |
| `watchtower15-bom` | A bill of materials that keeps the five artifacts at one version |

The framework an integration plugs into (Logback, Log4j 2, Micrometer, Spring Boot) is your application's own: the SDK never
chooses its version.

## Install

Gradle (Kotlin DSL):

```kotlin
dependencies {
    implementation(platform("com.watchtower15:watchtower15-bom:2.0.0"))
    implementation("com.watchtower15:watchtower15-java")
}
```

Maven:

```xml
<dependency>
  <groupId>com.watchtower15</groupId>
  <artifactId>watchtower15-java</artifactId>
  <version>2.0.0</version>
</dependency>
```

## Support policy

A new API operation is a minor release. A change that breaks a published signature of an exported package is a major release.

**Read-only split: pull requests are not accepted.** This repository is split from a private monorepo on each published
release; a change made here would be overwritten. Report a problem by email to contact@watchtower15.com.

## What becomes public

This folder's whole history: its commit subjects and their authors, in the public repository `watchtower15/watchtower15-java`.
