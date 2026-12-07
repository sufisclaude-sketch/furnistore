package com.furnistore.gateway;

import com.furnistore.gateway.security.GatewaySecurityConfiguration;
import jakarta.servlet.http.HttpServletRequest;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springdoc.webmvc.ui.SwaggerIndexPageTransformer;
import org.springdoc.webmvc.ui.SwaggerIndexTransformer;
import org.springdoc.webmvc.ui.SwaggerWelcomeCommon;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;
import org.springframework.web.servlet.resource.ResourceTransformerChain;
import org.springframework.web.servlet.resource.TransformedResource;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Signing in to the gateway's Swagger UI through the gateway session (dev and staging only), so it
 * works in every browser, including embedded ones where Swagger UI's "Authorize" popup cannot return
 * the code. Swagger UI gets a bar (from {@code furnistore-session.js}) with "Sign in" and "Sign out":
 * <ul>
 *   <li>{@code GET /swagger-ui/sign-in} requires a signed-in session, so the browser goes to Keycloak
 *       and back (GatewaySecurityConfiguration saves this one request), then lands on Swagger UI with
 *       the definition it came from;</li>
 *   <li>"Try it out" requests carry the session cookie and the CSRF header; the gateway relays the
 *       access token, which never reaches the browser.</li>
 * </ul>
 * "Authorize" (bearer token) still works where popups do.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "springdoc.swagger-ui.enabled", havingValue = "true")
class SwaggerUiSignInConfiguration {

    static final String SCRIPT = "/swagger-ui/furnistore-session.js";
    static final String SWAGGER_UI = "/swagger-ui/index.html";
    private static final Pattern DEFINITION = Pattern.compile("[a-z][a-z0-9-]{0,30}");

    /** Appended to swagger-initializer.js: loads the bar script next to it (relative to /swagger-ui/). */
    static final String LOADER = """

            ;(function () {
                var script = document.createElement('script');
                script.src = 'furnistore-session.js';
                document.head.appendChild(script);
            }());
            """;

    @Bean
    RouterFunction<ServerResponse> swaggerUiSignInRoutes() {
        Resource script = new ClassPathResource("swagger-ui-sign-in/furnistore-session.js");
        return RouterFunctions.route()
                .GET(GatewaySecurityConfiguration.SWAGGER_SIGN_IN, SwaggerUiSignInConfiguration::backToSwaggerUi)
                .GET(SCRIPT, request -> ServerResponse.ok()
                        .contentType(MediaType.parseMediaType("text/javascript"))
                        .cacheControl(CacheControl.noCache())
                        .body(script))
                .build();
    }

    /** Signed in by now: back to Swagger UI, on the definition the user had selected (validated, same site). */
    static ServerResponse backToSwaggerUi(ServerRequest request) {
        String target = request.param("definition")
                .filter(definition -> DEFINITION.matcher(definition).matches())
                .map(definition -> SWAGGER_UI + "?urls.primaryName=" + definition)
                .orElse(SWAGGER_UI);
        return ServerResponse.status(303).location(URI.create(target)).build();
    }

    @Bean
    SwaggerIndexTransformer indexPageTransformer(SwaggerUiConfigProperties config, SwaggerUiOAuthProperties oauth,
                                                 SwaggerWelcomeCommon welcome, ObjectMapperProvider objectMapper) {
        return new SignInIndexTransformer(config, oauth, welcome, objectMapper);
    }

    /** springdoc's transformer (it writes the configuration into swagger-initializer.js), plus the loader. */
    static final class SignInIndexTransformer extends SwaggerIndexPageTransformer {

        SignInIndexTransformer(SwaggerUiConfigProperties config, SwaggerUiOAuthProperties oauth,
                               SwaggerWelcomeCommon welcome, ObjectMapperProvider objectMapper) {
            super(config, oauth, welcome, objectMapper);
        }

        @Override
        public Resource transform(HttpServletRequest request, Resource resource, ResourceTransformerChain chain)
                throws IOException {
            Resource transformed = super.transform(request, resource, chain);
            if (transformed == resource) {
                return resource; // not swagger-initializer.js
            }
            String initializer = transformed.getContentAsString(StandardCharsets.UTF_8) + LOADER;
            return new TransformedResource(resource, initializer.getBytes(StandardCharsets.UTF_8));
        }
    }
}
