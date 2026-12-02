package com.memap.storage.config.security;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import jakarta.servlet.http.Cookie;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {
  @Value("${app.storage.cors-allowed-origins}")
  private String corsAllowedOrigins;

  private static final String[] PUBLIC_ENDPOINTS = {
      "/actuator/**",
      "/v3/api-docs",
      "/v3/api-docs/**",
      "/api-docs",
      "/api-docs/**",
      "/swagger-ui/**",
      "/swagger-ui.html",
      "/swagger-ui/index.html",
      "/file/*/access"
  };

  private final CustomAuthoritiesConverter customAuthoritiesConverter;
  private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
  private final InternalApiKeyFilter internalApiKeyFilter;
  private final MediaTokenService mediaTokenService;

  @Bean
  public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    http
        .csrf(AbstractHttpConfigurer::disable)
        .cors(cors -> cors.configurationSource(corsConfigurationSource()))
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(authorize -> authorize
            .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
            .requestMatchers(RegexRequestMatcher.regexMatcher(HttpMethod.GET,
                "^/file/(?:[0-9a-fA-F]{24}|[0-9a-fA-F-]{36})(/(?:access|download))?$" )).permitAll()
            .requestMatchers("/file/internal/**").permitAll()
            .anyRequest().authenticated())
        .addFilterBefore(internalApiKeyFilter, UsernamePasswordAuthenticationFilter.class)
        .oauth2ResourceServer(oauth2 -> oauth2
            .bearerTokenResolver(bearerTokenResolver())
            .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
            .authenticationEntryPoint(jwtAuthenticationEntryPoint))
        .exceptionHandling(exception -> exception
            .authenticationEntryPoint(jwtAuthenticationEntryPoint));

    return http.build();
  }

  @Bean
  public JwtDecoder jwtDecoder() {
    return new TrustedGatewayJwtDecoder(mediaTokenService);
  }

  @Bean
  public BearerTokenResolver bearerTokenResolver() {
    return request -> {
      String authorization = request.getHeader("Authorization");
      boolean mediaRoute = "GET".equals(request.getMethod())
          && request.getServletPath().matches("/file/[^/]+/access");
      if (authorization != null && authorization.startsWith("Bearer ")) {
        String token = authorization.substring(7);
        if (!isMediaToken(token) || mediaRoute) return token;
        return null;
      }
      if (!mediaRoute) return null;
      if (request.getCookies() == null) return null;
      for (Cookie cookie : request.getCookies()) {
        if ("media_token".equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank())
          return cookie.getValue();
      }
      return null;
    };
  }

  private boolean isMediaToken(String token) {
    try {
      return "media".equals(com.nimbusds.jwt.SignedJWT.parse(token)
          .getJWTClaimsSet().getStringClaim("purpose"));
    } catch (Exception ignored) {
      return false;
    }
  }

  @Bean
  public JwtAuthenticationConverter jwtAuthenticationConverter() {
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(customAuthoritiesConverter);
    return converter;
  }

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration configuration = new CorsConfiguration();
    configuration.setAllowedOrigins(Arrays.stream(corsAllowedOrigins.split(","))
        .map(String::trim).filter(origin -> !origin.isEmpty()).toList());
    configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
    configuration.setAllowedHeaders(List.of("*"));
    configuration.setAllowCredentials(true);
    configuration.setMaxAge(3600L);

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", configuration);
    return source;
  }
}
