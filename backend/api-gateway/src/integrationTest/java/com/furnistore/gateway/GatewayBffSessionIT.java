package com.furnistore.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.furnistore.gateway.GatewayTestSupport.last;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Client;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The BFF with a signed-in browser session: the session's access token is relayed as a bearer token,
 * browser credentials never reach the services, and state-changing calls need the CSRF token.
 */
@SpringBootTest(properties = {
        "management.otlp.metrics.export.enabled=false",
        "management.tracing.sampling.probability=0.0"
})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class GatewayBffSessionIT {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        GatewayTestSupport.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ClientRegistrationRepository clientRegistrations;

    @Test
    void shouldRelayTheSessionTokenAndStripBrowserCredentials() throws Exception {
        mvc.perform(get("/api/v1/products/77")
                        .with(session("session-access-token-1"))
                        .header("Cookie", "__Host-FS_SESSION=abc; other=1")
                        .header("X-XSRF-TOKEN", "csrf-value"))
                .andExpect(status().isOk());

        GatewayTestSupport.Received received = last("catalog");
        assertThat(received.uri()).isEqualTo("/api/v1/products/77");
        assertThat(received.authorization()).isEqualTo("Bearer session-access-token-1");
        assertThat(received.cookie()).as("session cookie must not leave the gateway").isNull();
        assertThat(received.xsrf()).isNull();
    }

    @Test
    void shouldRequireCsrfTokenForStateChangingSessionRequests() throws Exception {
        mvc.perform(post("/api/v1/invoices").with(session("session-access-token-2")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // The SPA flow: any response sets the XSRF-TOKEN cookie; the app echoes it in X-XSRF-TOKEN.
        MvcResult first = mvc.perform(get("/api/v1/invoices").with(session("session-access-token-2")))
                .andExpect(status().isOk()).andReturn();
        Cookie xsrf = first.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        assertThat(xsrf.getSecure()).isTrue();
        assertThat(xsrf.getAttribute("SameSite")).isEqualTo("Strict");
        assertThat(xsrf.isHttpOnly()).as("the SPA must be able to read it").isFalse();

        mvc.perform(post("/api/v1/invoices").with(session("session-access-token-2"))
                        .cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue()))
                .andExpect(status().isOk());
        assertThat(last("billing").method()).isEqualTo("POST");
        assertThat(last("billing").authorization()).isEqualTo("Bearer session-access-token-2");
        assertThat(last("billing").xsrf()).as("CSRF token stays at the gateway").isNull();

        mvc.perform(post("/api/v1/invoices").with(session("session-access-token-2"))
                        .cookie(xsrf).header("X-XSRF-TOKEN", "forged-" + xsrf.getValue()))
                .andExpect(status().isForbidden());
    }

    /** A signed-in browser session: OIDC login plus the authorized client holding the access token. */
    private RequestPostProcessor session(String accessToken) {
        ClientRegistration keycloak = clientRegistrations.findByRegistrationId("keycloak");
        String subject = UUID.randomUUID().toString();
        RequestPostProcessor login = oidcLogin()
                .clientRegistration(keycloak)
                .idToken(token -> token
                        .subject(subject)
                        .claim("organization", Map.of("demo", Map.of("tenant_id", List.of(UUID.randomUUID().toString())))));
        RequestPostProcessor client = oauth2Client("keycloak")
                .clientRegistration(keycloak)
                .principalName(subject)
                .accessToken(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, accessToken,
                        Instant.now(), Instant.now().plusSeconds(300)));
        return request -> client.postProcessRequest(login.postProcessRequest(request));
    }
}
