package com.memap.storage.config.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** Signs and verifies short-lived Storage-only credentials for native media requests. */
@Component
public class MediaTokenService {
  private static final String ISSUER = "memap-storage-media";
  private static final String AUDIENCE = "storage-media";
  private static final String PURPOSE = "media";

  @Value("${app.storage.media-token-secret:}")
  private String encodedSecret;

  @Value("${app.storage.media-token-ttl-seconds:900}")
  private long ttlSeconds;

  @Value("${app.storage.media-cookie-secure:true}")
  private boolean cookieSecure;

  public String issue(String userId, String fileId, boolean admin) {
    if (userId == null || userId.isBlank() || fileId == null || fileId.isBlank()) {
      throw new IllegalArgumentException("Media token subject and file ID are required");
    }
    if (ttlSeconds < 60 || ttlSeconds > 3600) {
      throw new IllegalStateException("Media token TTL must be between 60 and 3600 seconds");
    }
    Instant now = Instant.now();
    JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
        .issuer(ISSUER).audience(AUDIENCE).subject(userId)
        .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(ttlSeconds)))
        .claim("purpose", PURPOSE).claim("file_id", fileId);
    if (admin) claims.claim("realm_access", Map.of("roles", List.of("ADMIN")));
    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256)
        .type(JOSEObjectType.JWT).build(), claims.build());
    try {
      jwt.sign(new MACSigner(secret()));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException("Unable to sign media token", e);
    }
  }

  public Jwt decode(String token) {
    try {
      SignedJWT signed = SignedJWT.parse(token);
      if (!JWSAlgorithm.HS256.equals(signed.getHeader().getAlgorithm())
          || !signed.verify(new MACVerifier(secret()))) {
        throw new BadJwtException("Invalid media token signature");
      }
      JWTClaimsSet claims = signed.getJWTClaimsSet();
      Instant now = Instant.now();
      if (!ISSUER.equals(claims.getIssuer()) || claims.getAudience() == null
          || !claims.getAudience().contains(AUDIENCE)
          || !PURPOSE.equals(claims.getStringClaim("purpose"))
          || claims.getStringClaim("file_id") == null || claims.getStringClaim("file_id").isBlank()
          || claims.getSubject() == null || claims.getSubject().isBlank()
          || claims.getExpirationTime() == null || !claims.getExpirationTime().toInstant().isAfter(now)
          || claims.getIssueTime() == null || claims.getIssueTime().toInstant().isAfter(now.plusSeconds(60))) {
        throw new BadJwtException("Invalid or expired media token claims");
      }
      Map<String, Object> header = signed.getHeader().toJSONObject();
      Map<String, Object> values = new LinkedHashMap<>(claims.getClaims());
      values.replaceAll((key, value) -> value instanceof Date date ? date.toInstant() : value);
      return Jwt.withTokenValue(token).headers(map -> map.putAll(header))
          .claims(map -> map.putAll(values)).build();
    } catch (ParseException | JOSEException | IllegalStateException e) {
      throw new BadJwtException("Unable to verify media token", e);
    }
  }

  public long ttlSeconds() { return ttlSeconds; }

  public ResponseCookie cookie(String userId, String fileId, boolean admin, String gatewayPath) {
    String path = gatewayPath + "/file/" + fileId + "/access";
    return ResponseCookie.from("media_token", issue(userId, fileId, admin))
        .httpOnly(true).secure(cookieSecure).sameSite("Lax").path(path)
        .maxAge(java.time.Duration.ofSeconds(ttlSeconds)).build();
  }

  private byte[] secret() {
    if (encodedSecret == null || encodedSecret.isBlank()) {
      throw new IllegalStateException("MEDIA_TOKEN_SECRET must be configured");
    }
    byte[] key;
    try {
      key = Base64.getDecoder().decode(encodedSecret);
    } catch (IllegalArgumentException invalidBase64) {
      key = encodedSecret.getBytes(StandardCharsets.UTF_8);
    }
    if (key.length < 32) throw new IllegalStateException("MEDIA_TOKEN_SECRET must contain at least 32 bytes");
    return key;
  }
}
