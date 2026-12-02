# ADR-0009: Redis for cache and sessions, MinIO for object storage

- Status: Accepted (2026-12-02, product owner decision)
- Date: 2026-12-02

## Context

The platform needs:

- a key-value store for BFF sessions (Spring Session), caches (tenant settings, access snapshots,
  prices), rate limits (Bucket4j) and idempotency keys;
- an S3-compatible object store for product images, invoice PDFs, e-invoice XML and labels.

Both must run locally now (Docker Compose), on a client's intranet, and on AWS later.

Facts checked on 2026-12-02:

- **Redis** 8.12.0 is the latest GA (released 2026-11-22). Redis 8 is licensed RSALv2 / SSPLv1 /
  AGPLv3 (we use it unmodified, over the network). Amazon ElastiCache offers Redis OSS up to 7.2,
  plus Valkey (a Redis-compatible fork).
- **MinIO** community edition: the GitHub repo `minio/minio` is archived (read-only); the last
  upstream release is `RELEASE.2025-10-15T17-29-55Z`. The official `minio/minio` image is no longer
  on Docker Hub (404), and the Quay repository requires authentication. Chainguard publishes a
  free image built from source, `cgr.dev/chainguard/minio` (only the `latest` tag is free, rebuilt
  daily). The paid product is MinIO AIStor.

## Decision

1. **Redis** is the key-value store.
   - Local and on-prem: official `redis:8.12.0` image (Sentinel for HA on-prem when needed).
   - Code uses Lettuce through Spring Data Redis, Spring Session and Bucket4j only.
   - **Compatibility rule**: use only commands and data types available in Redis OSS 7.2 (strings,
     hashes, sets, sorted sets, streams, Lua/functions, TTLs). No Redis 8 query engine, JSON,
     time-series or vector types. This keeps the AWS move (ElastiCache Redis OSS 7.2 or Valkey) a
     configuration change. A Testcontainers test runs the Redis suite against a 7.2 image too.
   - Redis holds only rebuildable or short-lived data; losing it logs users out and empties caches,
     nothing more.
2. **MinIO** is the object store for local development and intranet installs; **Amazon S3** on AWS.
   - Image: `cgr.dev/chainguard/minio:latest`, **pinned by digest** in
     `infra/docker-compose/compose.yaml`, `TestImages.java` and (later) Helm values; the digest is
     bumped on purpose, after Trivy scanning, never pulled floating. Buckets are created by the
     pinned `cgr.dev/chainguard/minio-client` image.
   - Code talks to object storage only through an `ObjectStoragePort` in platform-commons,
     implemented with the AWS SDK v2 S3 client (endpoint override + path-style access for MinIO).
     No MinIO SDK and no MinIO admin API in application code.
   - Buckets, lifecycle rules and credentials are created by infrastructure scripts (`mc` in a
     compose init container locally), not by the services.
   - Tests use Testcontainers `MinIOContainer` with the Chainguard image declared as a compatible
     substitute for `minio/minio`.

## Consequences

- One familiar key-value store everywhere; the 7.2 compatibility rule costs us Redis 8-only
  features, which Phase 1 does not need.
- The upstream community repo is archived, so security fixes depend on who builds the image. The
  pinned Chainguard image (Step 1, 2026-12-02) reports `minio version RELEASE.2026-11-23T00-10-37Z`,
  built with Go 1.27.4 — newer than the last upstream tag, so Chainguard appears to build from a
  maintained source line. We have **not** verified which MinIO fixes that build contains. This is
  acceptable for local development.
  For **client intranet installs** we must re-check before the first install. Options then:
  keep the Chainguard image, buy MinIO AIStor, or use the client's own S3-compatible store. All of
  these work because the code only uses the S3 API.
- Because only `latest` is free on Chainguard, image digests must be recorded in the repo for
  reproducible builds.

## Alternatives considered

- **Valkey** instead of Redis: BSD licence and ElastiCache support; declined in favour of Redis.
  Still a drop-in option later because of the compatibility rule.
- **SeaweedFS, Garage, Ceph RGW** instead of MinIO: maintained S3-compatible stores; declined for
  now. Any of them can replace MinIO later without code changes.
- **Building MinIO ourselves** from the archived source: full control, but we would own patching
  an unmaintained code base.
