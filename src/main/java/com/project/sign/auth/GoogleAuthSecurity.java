package com.project.sign.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.util.HttpSessionMutexListener;

import java.net.URI;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.auth.google.enabled", havingValue = "true")
class GoogleAuthSecurity {
    @Bean
    ClientRegistrationRepository googleClientRegistration(
            @Value("${app.auth.google.client-id}") String clientId,
            @Value("${app.auth.google.client-secret}") String clientSecret,
            @Value("${app.auth.google.redirect-uri}") URI redirectUri,
            Environment environment) {
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw new IllegalStateException("Google OAuth requires a client ID and client secret");
        }
        boolean localHttp = !environment.matchesProfiles("prod") && "http".equals(redirectUri.getScheme())
                && "localhost".equals(redirectUri.getHost());
        if ((!localHttp && !"https".equals(redirectUri.getScheme())) || redirectUri.getHost() == null
                || !GoogleAuthController.CALLBACK.equals(redirectUri.getRawPath())
                || redirectUri.getRawQuery() != null || redirectUri.getRawFragment() != null
                || redirectUri.getRawUserInfo() != null) {
            throw new IllegalStateException("GOOGLE_OAUTH_REDIRECT_URI must use the configured Google callback path over HTTPS or local HTTP");
        }

        return new InMemoryClientRegistrationRepository(CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .issuerUri("https://accounts.google.com")
                .scope("openid", "email")
                .redirectUri(redirectUri.toString())
                .build());
    }

    @Bean
    HttpSessionMutexListener googleSessionMutex() {
        return new HttpSessionMutexListener();
    }

    @Bean
    @Order(2)
    SecurityFilterChain googleSecurity(HttpSecurity http, ClientRegistrationRepository registrations,
                                       GoogleAuthController controller,
                                       @Qualifier("apiCors") CorsConfigurationSource apiCors) throws Exception {
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(registrations, GoogleAuthController.AUTHORIZATION_BASE);
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        var oidcUserService = new OidcUserService();
        oidcUserService.setRetrieveUserInfo(request -> false);
        var completePath = PathPatternRequestMatcher.pathPattern(GoogleAuthController.COMPLETE);

        return http
                .securityMatcher(GoogleAuthController.START, GoogleAuthController.CALLBACK,
                        GoogleAuthController.SIGNUP, GoogleAuthController.COMPLETE)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .cors(cors -> cors.configurationSource(request -> {
                    CorsConfiguration config = apiCors.getCorsConfiguration(request);
                    if (config != null && completePath.matches(request)) {
                        config = new CorsConfiguration(config);
                        config.addAllowedHeader("X-CSRF-TOKEN");
                    }
                    return config;
                }))
                .csrf(csrf -> csrf.csrfTokenRepository(new HttpSessionCsrfTokenRepository()))
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.referrerPolicy(policy -> policy.policy(ReferrerPolicy.NO_REFERRER)))
                .exceptionHandling(errors -> errors.accessDeniedHandler(
                        (request, response, exception) -> controller.csrfDenied(response)))
                .oauth2Login(login -> login
                        .clientRegistrationRepository(registrations)
                        .authorizedClientRepository(new DiscardGoogleTokens())
                        .loginPage(GoogleAuthController.START)
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestRepository(new GoogleAuthorizationSession())
                                .authorizationRequestResolver(resolver))
                        .redirectionEndpoint(endpoint -> endpoint.baseUri(GoogleAuthController.CALLBACK))
                        .userInfoEndpoint(endpoint -> endpoint.oidcUserService(oidcUserService))
                        .successHandler(controller::callback)
                        .failureHandler((request, response, exception) -> controller.authenticationFailed(request, response,
                                exception instanceof OAuth2AuthenticationException oauth
                                        && OAuth2ErrorCodes.ACCESS_DENIED.equals(oauth.getError().getErrorCode()))))
                .build();
    }

    private static class GoogleAuthorizationSession implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
        private final HttpSessionOAuth2AuthorizationRequestRepository delegate =
                new HttpSessionOAuth2AuthorizationRequestRepository();

        @Override
        public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
            return delegate.loadAuthorizationRequest(request);
        }

        @Override
        public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                     HttpServletResponse response) {
            return delegate.removeAuthorizationRequest(request, response);
        }

        @Override
        public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                             HttpServletRequest request, HttpServletResponse response) {
            delegate.saveAuthorizationRequest(authorizationRequest, request, response);
            if (authorizationRequest != null) {
                var session = request.getSession();
                session.removeAttribute(GoogleAuthController.SIGNUP_ATTRIBUTE);
                String next = request.getParameter("next");
                session.setAttribute(GoogleAuthController.NEXT_ATTRIBUTE,
                        next != null && GoogleAuthController.REQUEST_DESTINATION.matcher(next).matches() ? next : null);
                session.setMaxInactiveInterval((int) GoogleAuthController.SIGNUP_LIFETIME.toSeconds());
            }
        }
    }

    private static class DiscardGoogleTokens implements OAuth2AuthorizedClientRepository {
        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(
                String registrationId, Authentication principal, HttpServletRequest request) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication principal,
                                         HttpServletRequest request, HttpServletResponse response) {}

        @Override
        public void removeAuthorizedClient(String registrationId, Authentication principal,
                                           HttpServletRequest request, HttpServletResponse response) {}
    }
}
