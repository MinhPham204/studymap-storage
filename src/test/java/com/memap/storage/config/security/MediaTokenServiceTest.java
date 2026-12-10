package com.memap.storage.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;
import org.springframework.test.util.ReflectionTestUtils;

class MediaTokenServiceTest {
  private final MediaTokenService tokens = new MediaTokenService();

  @BeforeEach
  void configureSigningKey() {
    ReflectionTestUtils.setField(tokens, "encodedSecret", Base64.getEncoder().encodeToString(
        "a-test-only-media-token-secret-that-is-at-least-32-bytes".getBytes(StandardCharsets.UTF_8)));
    ReflectionTestUtils.setField(tokens, "ttlSeconds", 900L);
  }

  @Test
  void signedTokenIsBoundToOneFileAndMediaPurpose() {
    String token = tokens.issue("student-1", "file-1", false);
    var decoded = tokens.decode(token);
    assertThat(decoded.getSubject()).isEqualTo("student-1");
    assertThat(decoded.getClaimAsString("file_id")).isEqualTo("file-1");
    assertThat(decoded.getClaimAsString("purpose")).isEqualTo("media");
    assertThat(decoded.getExpiresAt()).isNotNull();
    assertThat(decoded.getClaimAsMap("realm_access")).isNull();
  }

  @Test
  void tamperedTokenIsRejected() {
    String token = tokens.issue("student-1", "file-1", false);
    String tampered = token.substring(0, token.length() - 1) + (token.endsWith("a") ? "b" : "a");
    assertThatThrownBy(() -> tokens.decode(tampered)).isInstanceOf(RuntimeException.class);
  }

  @Test
  void cookieIsHttpOnlyFilePathScopedAndShortLived() {
    ReflectionTestUtils.setField(tokens, "cookieSecure", true);
    ResponseCookie cookie = tokens.cookie("admin-1", "file-2", true, "/storage");
    assertThat(cookie.isHttpOnly()).isTrue();
    assertThat(cookie.isSecure()).isTrue();
    assertThat(cookie.getSameSite()).isEqualTo("Lax");
    assertThat(cookie.getPath()).isEqualTo("/storage/file/file-2/access");
    assertThat(cookie.getMaxAge().toSeconds()).isEqualTo(900);
    assertThat(tokens.decode(cookie.getValue()).getClaimAsMap("realm_access").get("roles"))
        .isEqualTo(java.util.List.of("ADMIN"));
  }
}
