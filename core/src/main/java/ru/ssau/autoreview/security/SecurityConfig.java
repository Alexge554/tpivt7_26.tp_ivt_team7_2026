package ru.ssau.autoreview.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;

import jakarta.servlet.DispatcherType;
import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.service.GithubOAuth2UserService;
import ru.ssau.autoreview.service.UserSessionService;
import org.springframework.security.config.Customizer;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final GithubOAuth2UserService githubOAuth2UserService;
    private final GithubAuthenticationSuccessHandler githubSuccessHandler;
    private final GithubAuthenticationFailureHandler githubFailureHandler;
    private final SessionLogoutSuccessHandler logoutSuccessHandler;
    private final ApiSecurityExceptionHandler apiSecurityExceptionHandler;
    private final SessionCookieService sessionCookieService;
    private final UserSessionService userSessionService;

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${autoreview.security.session-cookie-secure}") boolean secure) throws Exception {
        CookieCsrfTokenRepository csrfTokenRepository = new CookieCsrfTokenRepository();

        csrfTokenRepository.setCookieCustomizer(cookie -> cookie
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/"));

        SessionAuthenticationFilter sessionAuthenticationFilter = new SessionAuthenticationFilter(
                sessionCookieService,
                userSessionService);

        http
                .cors(Customizer.withDefaults())
                .securityContext(context -> context
                        .securityContextRepository(
                                new NullSecurityContextRepository()))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(
                                SessionCreationPolicy.IF_REQUIRED))
                .requestCache(cache -> cache
                        .requestCache(new NullRequestCache()))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository))
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR)
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.GET,
                                "/",
                                "/health",
                                "/login",
                                "/oauth2/authorization/github",
                                "/login/oauth2/code/github",
                                "/api/v1/auth/csrf",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs",
                                "/v3/api-docs/**")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/rules",
                                "/api/v1/rules/*",
                                "/api/v1/analyses/*",
                                "/api/v1/analyses/*/findings",
                                "/api/v1/analyses/*/report.json",
                                "/api/v1/analyses/*/report.sarif",
                                "/api/v1/findings/*")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/analyses",
                                "/api/v1/analyses/*/cancel")
                        .permitAll()

                        .anyRequest()
                        .authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(apiSecurityExceptionHandler)
                        .accessDeniedHandler(apiSecurityExceptionHandler))
                .oauth2Login(oauth -> oauth
                        .userInfoEndpoint(userInfo -> userInfo
                                .userService(githubOAuth2UserService))
                        .successHandler(githubSuccessHandler)
                        .failureHandler(githubFailureHandler))
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .logoutSuccessHandler(logoutSuccessHandler))
                .addFilterBefore(
                        sessionAuthenticationFilter,
                        AnonymousAuthenticationFilter.class);

        return http.build();
    }
}
