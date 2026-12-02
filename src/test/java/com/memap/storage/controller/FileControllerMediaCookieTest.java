package com.memap.storage.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.memap.storage.config.security.MediaTokenService;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import com.memap.storage.service.IFileService;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

class FileControllerMediaCookieTest {
  @Test
  void issuesFileScopedHttpOnlyCookieOnlyAfterNormalFileAuthorization() {
    IFileService files = mock(IFileService.class);
    MediaTokenService tokens = new MediaTokenService();
    ReflectionTestUtils.setField(tokens, "encodedSecret", Base64.getEncoder().encodeToString(
        "a-test-only-media-token-secret-that-is-at-least-32-bytes".getBytes(StandardCharsets.UTF_8)));
    ReflectionTestUtils.setField(tokens, "ttlSeconds", 900L);
    var controller = new FileController(files, mock(RoadmapGrpcClient.class), tokens);
    FileMetadata metadata = FileMetadata.builder().id("file-1").ownerId("student-1").build();
    when(files.getFileMetadata("file-1")).thenReturn(metadata);

    var response = controller.issueMediaCookie("file-1", new UsernamePasswordAuthenticationToken(
        "student-1", "access-token", java.util.List.of()));

    assertThat(response.getStatusCode().value()).isEqualTo(204);
    assertThat(response.getBody()).isNull();
    String cookieHeader = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
    assertThat(cookieHeader).contains("HttpOnly", "SameSite=Lax", "Path=/storage/file/file-1/access");
    String token = cookieHeader.substring(cookieHeader.indexOf('=') + 1, cookieHeader.indexOf(';'));
    assertThat(tokens.decode(token).getSubject()).isEqualTo("student-1");
  }
}
