package com.Orka.config;

import com.Orka.Filter.JwtAuthenticationFilter;
import com.Orka.signin.ApiTokens;
import com.Orka.util.JwtUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfig {
    private final JwtUtil jwtUtil;
    private final ApiTokens apiTokens;
    /** The only web address whose pages may call Orka. */
    private final String orkaUrl;

    public SecurityConfig(JwtUtil jwtUtil, ApiTokens apiTokens, @Value("${orka.url}") String orkaUrl) {
        this.orkaUrl = orkaUrl;
        this.apiTokens = apiTokens;
        this.jwtUtil = jwtUtil;
    }
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception{
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(
                        session-> session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                ).cors(Customizer.withDefaults())
                .authorizeHttpRequests(
                        // /error must be reachable, or every unhandled exception is reported as 403.
                        auth->auth.requestMatchers("/api/auth/**", "/error").permitAll()
                                .requestMatchers("/api/run/**", "/api/definition/**", "/create/**").authenticated()
                                // Account, tokens, secrets, drafts: only for someone who signed in, not for a program with a token.
                                .anyRequest().hasAuthority(JwtAuthenticationFilter.SIGNED_IN)
                )
                // 401 tells the browser app to show the sign-in page; 403 means signed in but not allowed.
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterBefore(
                        new JwtAuthenticationFilter(jwtUtil, apiTokens),
                        UsernamePasswordAuthenticationFilter.class
                )
                .build();
    }
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();

        config.setAllowedOrigins(List.of(orkaUrl));
        config.setAllowedMethods(List.of("*"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);

        return source;
    }
}
