package com.project.sign.security;

import com.project.sign.auth.AuthController;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("dev & !prod")
class OpenApiConfig {

    static final String[] DOCUMENTATION_PATHS = {
            "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml"
    };
    private static final String BEARER_AUTH = "bearerAuth";

    @Bean
    OpenAPI signletterOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Signletter API").version("v1"))
                .components(new Components().addSecuritySchemes(BEARER_AUTH,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }

    @Bean
    OpenApiCustomizer documentAuthentication() {
        return api -> api.getPaths().forEach((path, item) -> item.readOperationsMap()
                .forEach((method, operation) -> documentAuthentication(path, method, operation)));
    }

    private void documentAuthentication(String path, PathItem.HttpMethod method, Operation operation) {
        if (method == PathItem.HttpMethod.POST && path.equals(AuthController.REFRESH_PATH)) {
            operation.setDescription("로그인 시 설정된 HttpOnly refreshToken 쿠키로 액세스 토큰을 갱신합니다.");
        } else if (method == PathItem.HttpMethod.POST && path.equals(AuthController.LOGOUT_PATH)) {
            operation.setDescription("브라우저의 HttpOnly refreshToken 쿠키를 만료시킵니다.");
        }

        boolean publicGet = method == PathItem.HttpMethod.GET && SecurityConfig.PUBLIC_GET_PATHS.contains(path);
        boolean publicPost = method == PathItem.HttpMethod.POST && SecurityConfig.PUBLIC_POST_PATHS.contains(path);
        if (!publicGet && !publicPost) {
            operation.addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
        }
    }
}
