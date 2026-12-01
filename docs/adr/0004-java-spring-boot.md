# ADR 0004 — Java 17 and Spring Boot 4.2, built with the Maven wrapper

**Status:** accepted · 2026-12-01

## Context

The brief offers C#/.NET or Java/Spring Boot and asks for the decision to be
defensible. The build machine has JDK 17 and Docker, and **no Maven or Gradle** on the
PATH.

## Decision

Java 17 with Spring Boot 4.2.0, built through a committed Maven wrapper.

The deciding factor was not scaffold speed — the initial recommendation was .NET on
those grounds. It is that the panel will probe anything in this repository, and the
right stack is the one whose behaviour I can account for line by line under
questioning.

Spring Boot 4.2.0 was confirmed against Maven Central's own `maven-metadata.xml`, not
taken from the generator: Spring Initializr advertised `4.2.0.RELEASE`, which does not
exist in Central, and the first build failed on an unresolvable parent POM. Boot 4.2.0
still baselines Java 17, which is what is installed here.

## Consequences

- Boot 4 renamed and split several starters. This project uses
  `spring-boot-starter-webmvc` (not `-web`), `spring-boot-starter-flyway`,
  `spring-boot-starter-kafka`, and per-feature `*-test` starters. Every artifact name
  was verified to resolve before being added.
- Boot 4 moves to Jackson 3. Code that touches JSON mapping directly must use the
  Jackson 3 packages; the serialisation layer is kept thin for that reason.
- The Maven wrapper is committed, so a reviewer with a JDK and Docker needs nothing
  else installed: `./mvnw test` works from a fresh clone.
- Documentation and Stack Overflow answers for Boot 3.x do not always apply. Accepted
  cost of being on the current release rather than pinning an unavailable one.

## Note on the local toolchain

The wrapper's `curl` download path fails on this machine with a Windows
certificate-revocation error. It was bootstrapped once by forcing the wrapper's
Java-based download path instead. The committed `mvnw` is **unmodified**: a local TLS
quirk does not belong in the repository, where it would weaken the download path for
everyone who clones it.
