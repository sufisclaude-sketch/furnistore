package com.furnistore.commons.web.openapi;

import com.furnistore.commons.core.money.Money;
import com.furnistore.commons.web.problem.ApiProblem;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.UUIDSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.Scopes;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * OpenAPI conventions shared by every service (CLAUDE.md "API"):
 * <ul>
 *   <li>Security schemes: OAuth2 Authorization Code + PKCE against Keycloak, and bearer JWT.</li>
 *   <li>Shared components documented once: {@code Problem}, {@code Money}, {@code Idempotency-Key}, {@code X-Branch-Id}.</li>
 *   <li>Swagger groups {@code all}, {@code public}, {@code admin}, {@code platform} driven by {@link ApiAudience}.</li>
 * </ul>
 */
@AutoConfiguration
@ConditionalOnClass({OpenAPI.class, GroupedOpenApi.class})
@EnableConfigurationProperties(FurniStoreOpenApiProperties.class)
public class OpenApiConventionsAutoConfiguration {

    public static final String OAUTH2_SCHEME = "keycloak";
    public static final String BEARER_SCHEME = "bearer-jwt";
    public static final String IDEMPOTENCY_KEY_PARAM = "IdempotencyKey";
    public static final String BRANCH_ID_PARAM = "BranchId";
    private static final String API_PATHS = "/api/**";

    @Bean
    @ConditionalOnMissingBean
    OpenAPI furniStoreOpenApi(FurniStoreOpenApiProperties properties,
                              @Value("${spring.application.version:0.1.0}") String version) {
        String oidc = properties.issuerUri() + "/protocol/openid-connect";
        Components components = new Components()
                .addSecuritySchemes(OAUTH2_SCHEME, new SecurityScheme()
                        .type(SecurityScheme.Type.OAUTH2)
                        .description("Log in with Keycloak (Authorization Code + PKCE, MFA for admins). "
                                + "The token's organization claim selects the tenant.")
                        .flows(new OAuthFlows().authorizationCode(new OAuthFlow()
                                .authorizationUrl(oidc + "/auth")
                                .tokenUrl(oidc + "/token")
                                .refreshUrl(oidc + "/token")
                                .scopes(new Scopes()
                                        .addString("openid", "OpenID Connect")
                                        .addString("organization", "Tenant (Keycloak organization) membership")))))
                .addSecuritySchemes(BEARER_SCHEME, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("Access token from Keycloak (mobile app and service-to-service calls)."))
                .addParameters(IDEMPOTENCY_KEY_PARAM, new HeaderParameter()
                        .name("Idempotency-Key")
                        .required(true)
                        .description("Client-generated UUID. Retrying with the same key returns the first result "
                                + "instead of creating a duplicate (invoices, payments, GRNs, adjustments).")
                        .schema(new UUIDSchema()))
                .addParameters(BRANCH_ID_PARAM, new HeaderParameter()
                        .name("X-Branch-Id")
                        .required(false)
                        .description("Branch the request acts on. Checked against the caller's branch scope; "
                                + "never selects the tenant.")
                        .schema(new UUIDSchema()));

        return new OpenAPI()
                .info(new Info()
                        .title(properties.title())
                        .description(properties.description())
                        .version(version))
                .components(components)
                .addSecurityItem(new SecurityRequirement().addList(OAUTH2_SCHEME, List.of("openid", "organization")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME));
    }

    /**
     * Shared schemas are added after springdoc has computed each group's schemas, because springdoc
     * rebuilds {@code components.schemas} per group and would otherwise drop schemas no endpoint references yet.
     */
    @Bean
    GlobalOpenApiCustomizer sharedSchemasCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            schemasOf(ApiProblem.class).forEach(openApi.getComponents()::addSchemas);
            schemasOf(Money.class).forEach(openApi.getComponents()::addSchemas);
        };
    }

    @Bean
    GroupedOpenApi allApiGroup() {
        return GroupedOpenApi.builder().group("all").displayName("All endpoints").pathsToMatch(API_PATHS).build();
    }

    @Bean
    GroupedOpenApi publicApiGroup() {
        return audienceGroup("public", "Tenant users", ApiAudience.Audience.PUBLIC);
    }

    @Bean
    GroupedOpenApi adminApiGroup() {
        return audienceGroup("admin", "Tenant administration", ApiAudience.Audience.ADMIN);
    }

    @Bean
    GroupedOpenApi platformApiGroup() {
        return audienceGroup("platform", "Platform (super-admin)", ApiAudience.Audience.PLATFORM);
    }

    private static GroupedOpenApi audienceGroup(String group, String displayName, ApiAudience.Audience audience) {
        return GroupedOpenApi.builder()
                .group(group)
                .displayName(displayName)
                .pathsToMatch(API_PATHS)
                .addOpenApiMethodFilter(method -> audienceOf(method) == audience)
                .build();
    }

    static ApiAudience.Audience audienceOf(Method method) {
        ApiAudience onMethod = method.getAnnotation(ApiAudience.class);
        if (onMethod != null) {
            return onMethod.value();
        }
        ApiAudience onType = method.getDeclaringClass().getAnnotation(ApiAudience.class);
        return onType != null ? onType.value() : ApiAudience.Audience.PUBLIC;
    }

    @SuppressWarnings("rawtypes")
    private static Map<String, Schema> schemasOf(Class<?> type) {
        return ModelConverters.getInstance(true).readAll(new AnnotatedType(type));
    }
}
