package com.furnistore.commons.test;

/**
 * Container images used by tests. Keep in sync with infra/docker-compose/compose.yaml so tests run
 * against the same versions as local development.
 */
public final class TestImages {

    public static final String POSTGRES = "postgres:18.7";
    public static final String KAFKA = "apache/kafka:4.2.2";
    public static final String REDIS = "redis:8.12.0";
    /** Redis OSS 7.2: the oldest version our code must stay compatible with (ADR-0009). */
    public static final String REDIS_COMPAT = "redis:7.2";
    public static final String KEYCLOAK = "quay.io/keycloak/keycloak:26.8.2";
    /** Dev mail catcher: receives the e-mails Keycloak sends in tests. */
    public static final String MAILPIT =
            "axllent/mailpit:v1.34.1@sha256:1c0beb8db617aa61841cfcbb166529a6c246f606059038e3b0bf08d609fbfb3d";
    public static final String MINIO =
            "cgr.dev/chainguard/minio@sha256:8cde9032435b9e5c99e2b19a72307e42ee733c8f7e00c918752a146564acae0e";

    private TestImages() {
    }
}
