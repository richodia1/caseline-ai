package ai.caseline.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import ai.caseline.services.RateLimitService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

@Configuration
public class SecurityConfiguration {
    @Bean
    UserDetailsService users(@Value("${caseline.demo}") boolean demo,
                            @Value("${caseline.operator-password}") String operator,
                            @Value("${caseline.viewer-password}") String viewer,
                            @Value("${server.servlet.session.cookie.secure}") boolean secure) {
        if ((!demo && !secure) || ((!demo || secure) && (operator.length() < 16 || viewer.length() < 16
                || operator.equals(viewer) || operator.contains("change-me") || viewer.contains("change-me")))) {
            throw new IllegalStateException("Deployment requires secure cookies and distinct strong operator and viewer passwords.");
        }
        var encoder = new BCryptPasswordEncoder();
        return new InMemoryUserDetailsManager(
                User.withUsername("operator").password("{bcrypt}" + encoder.encode(operator)).roles("OPERATOR").build(),
                User.withUsername("viewer").password("{bcrypt}" + encoder.encode(viewer)).roles("VIEWER").build());
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, RateLimitService limits) throws Exception {
        return http.addFilterBefore(new OncePerRequestFilter() {
                    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
                        if (request.getContentLengthLong() > 16_384) { response.setStatus(413); return; }
                        if (request.getRequestURI().equals("/api/login") && request.getMethod().equals("POST")) {
                            try { limits.check("login:" + request.getRemoteAddr(), 10); }
                            catch (ResponseStatusException e) { response.setStatus(429); return; }
                        }
                        chain.doFilter(request, response);
                    }
                }, UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/index.html", "/assets/**", "/favicon.svg", "/error",
                        "/api/v1/session", "/api/login", "/api/v1/system/status", "/actuator/health/**", "/twilio/**").permitAll()
                .anyRequest().authenticated())
                .csrf(csrf -> csrf.csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .ignoringRequestMatchers("/twilio/**"))
                .formLogin(form -> form.loginProcessingUrl("/api/login")
                        .successHandler((request, response, auth) -> response.setStatus(204))
                        .failureHandler((request, response, error) -> response.setStatus(401)))
                .logout(logout -> logout.logoutUrl("/api/logout")
                        .logoutSuccessHandler((request, response, auth) -> response.setStatus(204)))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) -> response.setStatus(401)))
                .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'")))
                .build();
    }
}
