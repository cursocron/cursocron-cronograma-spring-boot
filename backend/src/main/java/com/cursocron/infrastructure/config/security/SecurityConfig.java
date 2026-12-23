package com.cursocron.infrastructure.config.security;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.cursocron.infrastructure.config.security.csrf.CsrfCookieFilter;
import com.cursocron.infrastructure.config.security.csrf.SpaCsrfTokenRequestHandler;

// Configura rotas autenticadas e logout
@Configuration
public class SecurityConfig {

        @Bean
        CorsConfigurationSource corsConfigurationSource() {
                CorsConfiguration config = new CorsConfiguration();
                // Origens específicas, não use "*"
                config.setAllowedOrigins(List.of("http://localhost:3000"));
                config.setAllowedMethods(
                                List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
                config.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN", "Authorization"));
                config.setAllowCredentials(true); // Permite carregar cookies
                UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
                source.registerCorsConfiguration("/**", config);
                return source;
        }

        @Bean
        SecurityFilterChain apiSecurity(HttpSecurity http, Environment environment) throws Exception {
                if (environment.acceptsProfiles(Profiles.of("test"))) {
                        http.csrf(AbstractHttpConfigurer::disable);
                } else {
                        http.csrf(csrf -> csrf
                                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
                                        .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class);
                }
                http
                                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                                .authorizeHttpRequests(authorize -> authorize
                                                .requestMatchers(
                                                                "/error",
                                                                "/api/v1/auth/register",
                                                                "/api/v1/auth/login",
                                                                "/api/v1/auth/csrf",
                                                                "/actuator/health")
                                                .permitAll().anyRequest().authenticated())
                                .sessionManagement(
                                                session -> session.sessionFixation(
                                                                sessionFixation -> sessionFixation.changeSessionId()))
                                .logout(logout -> logout
                                                .logoutUrl("/api/v1/auth/logout")
                                                .deleteCookies("JSESSIONID")
                                                .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(
                                                                HttpStatus.NO_CONTENT)));

                return http.build();
        }
}
