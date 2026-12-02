package com.memap.storage.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;

class MediaBearerTokenResolverTest {
  private final MediaTokenService tokens = new MediaTokenService();
  private final SecurityConfig config = new SecurityConfig(null, null, null, tokens);

  @BeforeEach
  void configureSigningKey() {
    ReflectionTestUtils.setField(tokens, "encodedSecret", Base64.getEncoder().encodeToString(
        "a-test-only-media-token-secret-that-is-at-least-32-bytes".getBytes(StandardCharsets.UTF_8)));
    ReflectionTestUtils.setField(tokens, "ttlSeconds", 900L);
  }

  @Test
  void readsMediaCookieOnlyForTheNativeAccessGetRoute() {
    String token = tokens.issue("student-1", "file-1", false);
    MockHttpServletRequest mediaRequest = new MockHttpServletRequest("GET", "/file/file-1/access");
    mediaRequest.setServletPath("/file/file-1/access");
    mediaRequest.setCookies(new Cookie("media_token", token));
    assertThat(config.bearerTokenResolver().resolve(mediaRequest)).isEqualTo(token);

    MockHttpServletRequest apiRequest = new MockHttpServletRequest("GET", "/api/study");
    apiRequest.setServletPath("/api/study");
    apiRequest.setCookies(new Cookie("media_token", token));
    assertThat(config.bearerTokenResolver().resolve(apiRequest)).isNull();

    MockHttpServletRequest postRequest = new MockHttpServletRequest("POST", "/file/file-1/access");
    postRequest.setServletPath("/file/file-1/access");
    postRequest.setCookies(new Cookie("media_token", token));
    assertThat(config.bearerTokenResolver().resolve(postRequest)).isNull();
  }

  @Test
  void refusesMediaBearerOnBusinessRoutesButKeepsNormalGatewayBearer() {
    String mediaToken = tokens.issue("student-1", "file-1", false);
    MockHttpServletRequest mediaBearer = new MockHttpServletRequest("GET", "/api/study");
    mediaBearer.setServletPath("/api/study");
    mediaBearer.addHeader("Authorization", "Bearer " + mediaToken);
    assertThat(config.bearerTokenResolver().resolve(mediaBearer)).isNull();

    MockHttpServletRequest gatewayBearer = new MockHttpServletRequest("GET", "/api/study");
    gatewayBearer.setServletPath("/api/study");
    gatewayBearer.addHeader("Authorization", "Bearer gateway-jwt");
    assertThat(config.bearerTokenResolver().resolve(gatewayBearer)).isEqualTo("gateway-jwt");
  }

  @Test
  void credentialedCorsUsesExplicitOriginsInsteadOfWildcard() {
    ReflectionTestUtils.setField(config, "corsAllowedOrigins",
        "http://localhost:5173,https://admin.memap.id.vn,https://roadmap.memap.id.vn");
    CorsConfiguration cors = config.corsConfigurationSource().getCorsConfiguration(
        new MockHttpServletRequest("GET", "/file/file-1/access"));

    assertThat(cors.getAllowCredentials()).isTrue();
    assertThat(cors.getAllowedOrigins()).containsExactly("http://localhost:5173", "https://admin.memap.id.vn",
        "https://roadmap.memap.id.vn");
    assertThat(cors.getAllowedOriginPatterns()).isNullOrEmpty();
  }
}
