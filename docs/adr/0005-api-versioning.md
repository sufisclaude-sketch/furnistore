# ADR-0005: API versioning

- Status: Proposed
- Date: 2026-12-02

## Context

The web app and the Flutter app are generated from the merged OpenAPI spec. Mobile apps stay
installed for months, so old clients keep calling the API after new releases. We need a clear,
cacheable, easy-to-route version scheme and a guard against accidental breaking changes.

## Decision

1. **Major version in the URI path**: `/api/v1/...`. The gateway routes by path; Swagger groups by version.
2. Use **Spring Framework 7 built-in API versioning** (`ApiVersionConfigurer` with the path-segment
   strategy, `@RequestMapping(version = "1")`) instead of hand-rolled prefixes, so a v2 handler
   can live next to v1 in the same controller where that is simpler.
3. Within a major version only **backward-compatible** changes: add optional fields, add
   endpoints, add enum values only where clients are documented to tolerate unknown values.
   Clients must ignore unknown fields.
4. A breaking change creates `v2` of the affected resources only. `v1` stays for at least
   **12 months** after `v2` ships, and is marked with `Deprecation` and `Sunset` headers (RFC 9745,
   RFC 8594) and `deprecated: true` in OpenAPI.
5. **CI gate**: each service's spec is exported, merged into `docs/openapi/furnistore.yaml`,
   linted with Spectral, and compared with `main` using openapi-diff; a breaking change in an
   existing version fails the build.
6. The mobile app sends `X-Client-Version`; the gateway can return `426 Upgrade Required` (with
   a problem+json body) below a minimum version set per environment.
7. Event schemas are versioned separately (topic suffix `.v1`, see ADR-0003).

## Consequences

- Version is visible in logs, routes and caches; easy to reason about.
- Multiple major versions mean duplicated handlers for a while; keep the overlap short and narrow.
- Requires discipline on enum evolution; documented in the API style guide.

## Alternatives considered

- **Header or media-type versioning** (`Accept: application/vnd.furnistore.v1+json`): cleaner
  URIs, but harder to route, cache and test by hand.
- **No versioning, evolve only**: fails as soon as one breaking change is unavoidable.
