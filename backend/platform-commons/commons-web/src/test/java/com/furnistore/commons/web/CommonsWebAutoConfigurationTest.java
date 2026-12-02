package com.furnistore.commons.web;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.web.openapi.ApiAudience;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "springdoc.api-docs.enabled=true",
        "furnistore.openapi.title=Test API",
        "furnistore.openapi.issuer-uri=http://idp.test/realms/furnistore"
})
@AutoConfigureMockMvc
class CommonsWebAutoConfigurationTest {

    @Autowired
    MockMvcTester mvc;

    @Nested
    class ProblemResponses {

        @Test
        void shouldMapDomainExceptionToItsCodeAndStatus() {
            assertThat(mvc.get().uri("/api/v1/test/domain"))
                    .hasStatus(422)
                    .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .bodyJson()
                    .satisfies(json -> {
                        json.assertThat().extractingPath("$.code").isEqualTo("BUSINESS_RULE_VIOLATION");
                        json.assertThat().extractingPath("$.type").isEqualTo("urn:furnistore:problem:business-rule-violation");
                        json.assertThat().extractingPath("$.title").isEqualTo("Business rule violated");
                        json.assertThat().extractingPath("$.detail").isEqualTo("Only 2 units are available");
                        json.assertThat().extractingPath("$.instance").isEqualTo("/api/v1/test/domain");
                        json.assertThat().extractingPath("$.status").isEqualTo(422);
                    });
        }

        @Test
        void shouldReturn404ForMissingResource() {
            assertThat(mvc.get().uri("/api/v1/test/not-found"))
                    .hasStatus(404)
                    .bodyJson().extractingPath("$.code").isEqualTo("RESOURCE_NOT_FOUND");
        }

        @Test
        void shouldListFieldViolationsForInvalidBody() {
            assertThat(mvc.post().uri("/api/v1/test/items")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"\",\"quantity\":0}"))
                    .hasStatus(400)
                    .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .bodyJson()
                    .satisfies(json -> {
                        json.assertThat().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                        json.assertThat().extractingPath("$.errors[0].field").isEqualTo("name");
                        json.assertThat().extractingPath("$.errors[1].field").isEqualTo("quantity");
                    });
        }

        @Test
        void shouldReportInvalidRequestParameters() {
            assertThat(mvc.get().uri("/api/v1/test/page?size=0"))
                    .hasStatus(400)
                    .bodyJson()
                    .satisfies(json -> {
                        json.assertThat().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
                        json.assertThat().extractingPath("$.errors[0].field").isEqualTo("size");
                    });
        }

        @Test
        void shouldRejectMalformedJson() {
            assertThat(mvc.post().uri("/api/v1/test/items")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{not json"))
                    .hasStatus(400)
                    .bodyJson().extractingPath("$.code").isEqualTo("MALFORMED_REQUEST");
        }

        @Test
        void shouldAnswerUnknownPathWith404Problem() {
            assertThat(mvc.get().uri("/api/v1/does-not-exist"))
                    .hasStatus(404)
                    .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .bodyJson().extractingPath("$.code").isEqualTo("RESOURCE_NOT_FOUND");
        }

        @Test
        void shouldAnswerWrongMethodWith405Problem() {
            assertThat(mvc.delete().uri("/api/v1/test/domain"))
                    .hasStatus(405)
                    .bodyJson().extractingPath("$.code").isEqualTo("METHOD_NOT_ALLOWED");
        }

        @Test
        void shouldHideDetailsOfUnexpectedErrors() {
            assertThat(mvc.get().uri("/api/v1/test/boom"))
                    .hasStatus(500)
                    .bodyJson().extractingPath("$.code").isEqualTo("INTERNAL_ERROR");
            assertThat(mvc.get().uri("/api/v1/test/boom"))
                    .body().asString()
                    .doesNotContain("secret-host")
                    .doesNotContain("IllegalStateException")
                    .doesNotContain("at com.furnistore");
        }
    }

    @Nested
    class OpenApiConventions {

        @Test
        void shouldPublishOpenApi31WithKeycloakAndBearerSchemes() {
            assertThat(mvc.get().uri("/v3/api-docs/all"))
                    .hasStatusOk()
                    .bodyJson()
                    .satisfies(json -> {
                        json.assertThat().extractingPath("$.openapi").asString().startsWith("3.1");
                        json.assertThat().extractingPath("$.info.title").isEqualTo("Test API");
                        json.assertThat()
                                .extractingPath("$.components.securitySchemes.keycloak.flows.authorizationCode.authorizationUrl")
                                .isEqualTo("http://idp.test/realms/furnistore/protocol/openid-connect/auth");
                        json.assertThat()
                                .extractingPath("$.components.securitySchemes.bearer-jwt.scheme").isEqualTo("bearer");
                        json.assertThat().extractingPath("$.components.parameters.IdempotencyKey.name")
                                .isEqualTo("Idempotency-Key");
                        json.assertThat().extractingPath("$.components.parameters.BranchId.name")
                                .isEqualTo("X-Branch-Id");
                        json.assertThat().extractingPath("$.components.schemas.Problem").isNotNull();
                        json.assertThat().extractingPath("$.components.schemas.Money").isNotNull();
                    });
        }

        @Test
        void shouldSplitEndpointsIntoAudienceGroups() {
            assertThat(mvc.get().uri("/v3/api-docs/public")).hasStatusOk().bodyJson()
                    .satisfies(json -> {
                        json.assertThat().extractingPath("$.paths['/api/v1/test/domain']").isNotNull();
                        json.assertThat().doesNotHavePath("$.paths['/api/v1/test/admin-only']");
                        json.assertThat().doesNotHavePath("$.paths['/api/v1/test/platform-only']");
                    });
            assertThat(mvc.get().uri("/v3/api-docs/admin")).hasStatusOk().bodyJson()
                    .satisfies(json -> {
                        json.assertThat().extractingPath("$.paths['/api/v1/test/admin-only']").isNotNull();
                        json.assertThat().doesNotHavePath("$.paths['/api/v1/test/domain']");
                    });
            assertThat(mvc.get().uri("/v3/api-docs/platform")).hasStatusOk().bodyJson()
                    .satisfies(json -> {
                        json.assertThat().extractingPath("$.paths['/api/v1/test/platform-only']").isNotNull();
                        json.assertThat().doesNotHavePath("$.paths['/api/v1/test/admin-only']");
                    });
        }
    }

    @SpringBootApplication
    static class TestApplication {

        record NewItem(@NotBlank String name, @Positive int quantity) {
        }

        @RestController
        @RequestMapping("/api/v1/test")
        static class TestController {

            @GetMapping("/domain")
            String domain() {
                throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "Only 2 units are available");
            }

            @GetMapping("/not-found")
            String notFound() {
                throw new ResourceNotFoundException("Product");
            }

            @PostMapping("/items")
            NewItem create(@Valid @RequestBody NewItem item) {
                return item;
            }

            @GetMapping("/page")
            String page(@RequestParam @Min(1) int size) {
                return "size=" + size;
            }

            @GetMapping("/boom")
            String boom() {
                throw new IllegalStateException("connection to jdbc:postgresql://secret-host failed");
            }

            @GetMapping("/admin-only")
            @ApiAudience(ApiAudience.Audience.ADMIN)
            String adminOnly() {
                return "admin";
            }

            @GetMapping("/platform-only")
            @ApiAudience(ApiAudience.Audience.PLATFORM)
            String platformOnly() {
                return "platform";
            }
        }
    }
}
