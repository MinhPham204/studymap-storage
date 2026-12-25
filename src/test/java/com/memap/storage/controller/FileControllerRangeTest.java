package com.memap.storage.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import com.memap.storage.service.IFileService;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

/** add-community-reply-images-and-post-clips task 1.6: 206/416, headers and authorization before any byte. */
class FileControllerRangeTest {
    static final byte[] DATA = "0123456789".getBytes(StandardCharsets.UTF_8);
    private final IFileService files = mock(IFileService.class);
    private final RoadmapGrpcClient roadmap = mock(RoadmapGrpcClient.class);
    private final FileController controller = new FileController(files, roadmap);
    private final UsernamePasswordAuthenticationToken owner = new UsernamePasswordAuthenticationToken("owner", "n/a", List.of());

    @BeforeEach void setup() {
        when(files.getFileMetadata("f1")).thenReturn(FileMetadata.builder().id("f1").ownerId("owner").originalName("clip.mp4")
                .contentType("video/mp4").size((long) DATA.length).md5Checksum("abc").build());
        when(files.download("f1")).thenReturn(new ByteArrayResource(DATA));
        when(files.downloadRange(eq("f1"), anyLong(), anyLong())).thenAnswer(call -> {
            int offset = (int) (long) call.getArgument(1);
            int length = (int) (long) call.getArgument(2);
            return new ByteArrayResource(Arrays.copyOfRange(DATA, offset, offset + length));
        });
    }
    private static String text(ResponseEntity<Resource> response) throws Exception {
        return new String(response.getBody().getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test void validRangeReturns206WithContentRange() throws Exception {
        var response = controller.access("f1", owner, "bytes=2-4");
        assertThat(response.getStatusCode().value()).isEqualTo(206);
        assertThat(response.getHeaders().getFirst("Content-Range")).isEqualTo("bytes 2-4/10");
        assertThat(response.getHeaders().getFirst("Content-Length")).isEqualTo("3");
        assertThat(response.getHeaders().getFirst("Accept-Ranges")).isEqualTo("bytes");
        assertThat(response.getHeaders().containsKey("Content-MD5")).isFalse();
        assertThat(text(response)).isEqualTo("234");
        verify(files).downloadRange("f1", 2, 3);
    }
    @Test void openEndedAndSuffixRangesAreClampedToTheFile() throws Exception {
        assertThat(text(controller.download("f1", owner, "bytes=7-"))).isEqualTo("789");
        assertThat(text(controller.download("f1", owner, "bytes=-4"))).isEqualTo("6789");
        var clamped = controller.download("f1", owner, "bytes=8-99");
        assertThat(clamped.getHeaders().getFirst("Content-Range")).isEqualTo("bytes 8-9/10");
    }
    @Test void aRangeStartingPastTheEndIs416() {
        var response = controller.access("f1", owner, "bytes=10-20");
        assertThat(response.getStatusCode().value()).isEqualTo(416);
        assertThat(response.getHeaders().getFirst("Content-Range")).isEqualTo("bytes */10");
        assertThat(response.getBody()).isNull();
        verify(files, never()).downloadRange(anyString(), anyLong(), anyLong());
    }
    @Test void noRangeKeepsTheWholeFileAndMalformedRangeReturns416() throws Exception {
        var whole = controller.access("f1", owner, null);
        assertThat(whole.getStatusCode().value()).isEqualTo(200);
        assertThat(whole.getHeaders().getFirst("Content-Length")).isEqualTo("10");
        assertThat(whole.getHeaders().getFirst("Content-MD5")).isEqualTo("abc");
        assertThat(whole.getHeaders().getFirst("Accept-Ranges")).isEqualTo("bytes");
        assertThat(text(whole)).isEqualTo("0123456789");
        assertThat(controller.access("f1", owner, "items=1-2").getStatusCode().value()).isEqualTo(416);
        assertThat(controller.access("f1", owner, "bytes=abc").getStatusCode().value()).isEqualTo(416);
    }
    @Test void onlyInlineAccessIsMarkedNosniff() {
        assertThat(controller.access("f1", owner, null).getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(controller.access("f1", owner, "bytes=0-1").getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        var download = controller.download("f1", owner, null);
        assertThat(download.getHeaders().getFirst("Content-Disposition")).startsWith("attachment");
        assertThat(download.getHeaders().containsKey("X-Content-Type-Options")).isFalse();
    }
    @Test void aRangeRequestIsStillAuthorizedBeforeAnyByteIsRead() {
        when(roadmap.canAccessCommunityFile("f1", "intruder", false)).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(true).build());
        var intruder = new UsernamePasswordAuthenticationToken("intruder", "n/a", List.of());
        assertThatThrownBy(() -> controller.access("f1", intruder, "bytes=0-1")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.download("f1", intruder, "bytes=0-1")).isInstanceOf(ResponseStatusException.class);
        verify(files, never()).downloadRange(anyString(), anyLong(), anyLong());
        verify(files, never()).download(anyString());
    }

    @Test void fileScopedMediaIdentityCannotReadAnotherFileRange() {
        Jwt media = Jwt.withTokenValue("media")
                .header("alg", "HS256").subject("owner")
                .claim("purpose", "media").claim("file_id", "f2").build();
        var authentication = new JwtAuthenticationToken(media);
        assertThatThrownBy(() -> controller.access("f1", authentication, "bytes=0-1"))
                .isInstanceOf(ResponseStatusException.class);
        verify(files, never()).downloadRange(anyString(), anyLong(), anyLong());
        verify(files, never()).download(anyString());
    }
}
