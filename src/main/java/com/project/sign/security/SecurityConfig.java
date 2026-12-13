package com.project.sign.security;

import com.project.sign.auth.AuthController;
import com.project.sign.member.controller.CreatorController;
import com.project.sign.member.controller.MemberController;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfig {

    static final List<String> PUBLIC_GET_PATHS = List.of(
            MemberController.ALLOW_CREATOR_PATH, MemberController.REQUESTABLE_CREATOR_PAGE,
            MemberController.REQUESTABLE_CREATOR_DETAIL, MemberController.PUBLIC_PROFILE_IMAGE,
            MemberController.PUBLIC_PLATFORM_IMAGE, CreatorController.PLATFORM);
    static final List<String> PUBLIC_POST_PATHS = List.of(
            AuthController.LOGIN_PATH, AuthController.REGISTER_PATH,
            AuthController.REFRESH_PATH, AuthController.LOGOUT_PATH);

    @Bean
    @Order(1)
    @Profile("dev & !prod")
    SecurityFilterChain h2ConsoleSecurity(HttpSecurity http,
                                          @Value("${spring.h2.console.path:/h2-console}") String consolePath)
            throws Exception {
        return http
                .securityMatcher(PathPatternRequestMatcher.pathPattern(consolePath + "/**"))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .build();
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, CorsConfigurationSource apiCors, JsonMapper jsonMapper,
                                    Environment environment,
                                    @Value("${spring.h2.console.path:/h2-console}") String consolePath)
            throws Exception {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtConfig.ROLE_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter authentication = new JwtAuthenticationConverter();
        authentication.setJwtGrantedAuthoritiesConverter(authorities);

        BearerTokenAuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
        AuthenticationEntryPoint authenticationEntryPoint = (request, response, exception) -> {
            bearerEntryPoint.commence(request, response, exception);
            if (response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
                writeError(response, jsonMapper, ErrorCode.UNAUTHORIZED);
            }
        };

        BearerTokenAccessDeniedHandler bearerAccessDeniedHandler = new BearerTokenAccessDeniedHandler();
        AccessDeniedHandler accessDeniedHandler = (request, response, exception) -> {
            bearerAccessDeniedHandler.handle(request, response, exception);
            writeError(response, jsonMapper, ErrorCode.FORBIDDEN);
        };

        return http
                .cors(cors -> cors.configurationSource(apiCors))
                .csrf(csrf -> csrf.ignoringRequestMatchers(PathPatternRequestMatcher.pathPattern("/api/**")))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> {
                    auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                            .requestMatchers(PathPatternRequestMatcher.pathPattern(consolePath + "/**")).denyAll();
                    if (environment.matchesProfiles("dev & !prod")) {
                        auth.requestMatchers(HttpMethod.GET, OpenApiConfig.DOCUMENTATION_PATHS).permitAll();
                    }
                    auth.requestMatchers(HttpMethod.GET, PUBLIC_GET_PATHS.toArray(String[]::new)).permitAll()
                            .requestMatchers(HttpMethod.POST, PUBLIC_POST_PATHS.toArray(String[]::new)).permitAll()
                            .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                            .anyRequest().authenticated();
                })
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .oauth2ResourceServer(resource -> resource
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authentication)))
                .build();
    }

    private static void writeError(HttpServletResponse response, JsonMapper jsonMapper, ErrorCode errorCode)
            throws IOException {
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), ErrorResponse.of(errorCode));
    }

    @Bean
    CorsConfigurationSource apiCors(
            @Value("${FRONTEND_ORIGIN:${app.cors.frontend-origin:}}") String frontendOrigin,
            Environment environment) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        CorsConfiguration cors = new CorsConfiguration();
        if (!frontendOrigin.isBlank()) {
            cors.addAllowedOrigin(validateOrigin(frontendOrigin));
        }
        String localOrigin = "http://localhost:3000";
        if (environment.matchesProfiles("dev & !prod") && !localOrigin.equals(frontendOrigin)) {
            cors.addAllowedOrigin(localOrigin);
        }
        if (cors.getAllowedOrigins() != null) {
            cors.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
            cors.setAllowCredentials(true);
            source.registerCorsConfiguration("/api/**", cors);
        }
        return source;
    }

    private static String validateOrigin(String value) {
        URI origin;
        try {
            origin = URI.create(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("FRONTEND_ORIGIN must be a single HTTP or HTTPS origin");
        }
        if ((!"http".equals(origin.getScheme()) && !"https".equals(origin.getScheme()))
                || origin.getHost() == null || origin.getRawUserInfo() != null
                || !origin.getRawPath().isEmpty() || origin.getRawQuery() != null || origin.getRawFragment() != null) {
            throw new IllegalStateException("FRONTEND_ORIGIN must be a single HTTP or HTTPS origin");
        }
        return value;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    AuthenticationManager memberAuthentication(UserDetailsService memberDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(memberDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }
}
