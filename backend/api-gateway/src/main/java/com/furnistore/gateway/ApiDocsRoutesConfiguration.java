package com.furnistore.gateway;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.setPath;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;

/**
 * Proxies {@code GET /api-docs/{service}} to that service's {@code /v3/api-docs/all}, so the gateway
 * can serve ONE Swagger UI with a dropdown per service. Only active when
 * {@code furnistore.gateway.api-docs.enabled=true} (dev/staging); never in production.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "furnistore.gateway.api-docs.enabled", havingValue = "true")
class ApiDocsRoutesConfiguration {

    static final String SERVICE_SPEC_PATH = "/v3/api-docs/all";

    @Bean
    RouterFunction<ServerResponse> apiDocsRoutes(GatewayProperties properties) {
        RouterFunction<ServerResponse> routes = null;
        for (var service : properties.services().entrySet()) {
            RouterFunction<ServerResponse> route = route("api-docs-" + service.getKey())
                    .GET("/api-docs/" + service.getKey(), http())
                    .before(uri(service.getValue()))
                    .before(setPath(SERVICE_SPEC_PATH))
                    .build();
            routes = routes == null ? route : routes.and(route);
        }
        if (routes == null) {
            throw new IllegalStateException("furnistore.gateway.services must list at least one service");
        }
        return routes;
    }
}
