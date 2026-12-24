
package tomato_live.config;

import tomato_live.auth.JwtAuthenticationFilter;
import tomato_live.auth.JwtService;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtService jwtService;

    public SecurityConfig(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http)
            throws Exception {

        JwtAuthenticationFilter jwtFilter =
                new JwtAuthenticationFilter(jwtService);

        http
                .csrf(csrf -> csrf.disable())

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .authorizeHttpRequests(auth -> auth

                        // Public authentication endpoints
                        .requestMatchers(
                                "/api/auth/register",
                                "/api/auth/login"
                        ).permitAll()

                        // Swagger documentation - public access
                        .requestMatchers(
                                "/docs",
                                "/docs/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs",
                                "/v3/api-docs/**"
                        ).permitAll()

                        // Evaluation actors
                        .requestMatchers(
                                "/api/eval/**"
                        ).permitAll()

                        // OPTIONS requests
                        .requestMatchers(
                                HttpMethod.OPTIONS, "/**"
                        ).permitAll()

                        // Payment webhook verifies its own signature
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/payments/webhook"
                        ).permitAll()

                        // Customer operations
                        .requestMatchers(
                                HttpMethod.POST, "/api/orders"
                        ).hasAnyRole("CUSTOMER", "ADMIN")

                        // Restaurant updates order status
                        .requestMatchers(
                                HttpMethod.POST, "/api/orders/*/status"
                        ).hasAnyRole("RESTAURANT", "ADMIN")

                        // Rider location updates
                        .requestMatchers(
                                HttpMethod.POST, "/api/riders/*/location"
                        ).hasAnyRole("RIDER", "ADMIN")

                        // Rider offers and acceptance
                        .requestMatchers(
                                "/api/riders/*/offers",
                                "/api/riders/*/offers/*/accept"
                        ).hasAnyRole("RIDER", "ADMIN")

                        // Customer support
                        .requestMatchers(
                                "/api/support/**"
                        ).hasAnyRole("CUSTOMER", "ADMIN")

                        // Order tracking
                        .requestMatchers(
                                HttpMethod.GET, "/api/orders/*/track"
                        ).hasAnyRole("CUSTOMER", "RIDER", "ADMIN")

                        // Read order details
                        .requestMatchers(
                                HttpMethod.GET, "/api/orders/**"
                        ).hasAnyRole(
                                "CUSTOMER", "RESTAURANT",
                                "RIDER", "ADMIN"
                        )

                        // All remaining APIs require authentication
                        .anyRequest().authenticated()
                )

                .addFilterBefore(
                        jwtFilter,
                        UsernamePasswordAuthenticationFilter.class
                );

        return http.build();
    }
}