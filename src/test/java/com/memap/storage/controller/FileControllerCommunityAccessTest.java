package com.memap.storage.controller;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import com.memap.storage.service.IFileService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

/** add-community-reply-images-and-post-clips task 1.4: files without a roadmap reference ask roadmap-service about Community. */
class FileControllerCommunityAccessTest {
    private final IFileService files = mock(IFileService.class);
    private final RoadmapGrpcClient roadmap = mock(RoadmapGrpcClient.class);
    private final FileController controller = new FileController(files, roadmap);

    private static CanAccessRoadmapFileResponse answer(boolean allowed, boolean verified) {
        return CanAccessRoadmapFileResponse.newBuilder().setAllowed(allowed).setScope("COMMUNITY").setVerified(verified).build();
    }
    private static UsernamePasswordAuthenticationToken user(String id) {
        return new UsernamePasswordAuthenticationToken(id, "n/a", List.of());
    }
    private void authorize(FileMetadata metadata, UsernamePasswordAuthenticationToken who) {
        ReflectionTestUtils.invokeMethod(controller, "authorizeFile", metadata, who);
    }
    private static FileMetadata plain(String owner) { return FileMetadata.builder().id("f1").ownerId(owner).build(); }

    @Test void ownerIsAllowedWithoutAnyRpc() {
        authorize(plain("owner"), user("owner"));
        verify(roadmap, never()).canAccessCommunityFile(anyString(), anyString(), anyBoolean());
    }
    @Test void communityFileIsAllowedForOtherUsersAndGuests() {
        when(roadmap.canAccessCommunityFile("f1", "reader", false)).thenReturn(answer(true, true));
        when(roadmap.canAccessCommunityFile("f1", "", false)).thenReturn(answer(true, true));
        authorize(plain("owner"), user("reader"));
        authorize(plain("owner"), null);
        verify(roadmap).canAccessCommunityFile("f1", "reader", false);
        verify(roadmap).canAccessCommunityFile("f1", "", false);
    }
    @Test void communityFileThatIsNotVisibleIsDenied() {
        when(roadmap.canAccessCommunityFile("f1", "reader", false)).thenReturn(answer(false, true));
        assertThatThrownBy(() -> authorize(plain("owner"), user("reader"))).isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode().value()).isEqualTo(403);
    }
    @Test void anUnverifiedOrMissingAnswerFailsClosed() {
        when(roadmap.canAccessCommunityFile("f1", "reader", false)).thenReturn(answer(true, false));
        assertThatThrownBy(() -> authorize(plain("owner"), user("reader"))).isInstanceOf(ResponseStatusException.class);
        when(roadmap.canAccessCommunityFile("f1", "other", false)).thenReturn(null);
        assertThatThrownBy(() -> authorize(plain("owner"), user("other"))).isInstanceOf(ResponseStatusException.class);
    }
    @Test void roadmapFilesKeepTheOldPathAndNeverAskCommunity() {
        var metadata = FileMetadata.builder().id("f1").ownerId("owner").roadmapId("r1").build();
        when(roadmap.canAccessRoadmapFile("r1", "f1", "reader"))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("NONE").build());
        assertThatThrownBy(() -> authorize(metadata, user("reader"))).isInstanceOf(ResponseStatusException.class);
        verify(roadmap, never()).canAccessCommunityFile(anyString(), anyString(), anyBoolean());
    }
    @Test void downloadAccessAndInfoAllUseTheCommunityCheckBeforeAnyBytes() {
        when(files.getFileMetadata("f1")).thenReturn(plain("owner"));
        when(roadmap.canAccessCommunityFile("f1", "reader", false)).thenReturn(answer(false, true));
        assertThatThrownBy(() -> controller.access("f1", user("reader"), null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.download("f1", user("reader"), null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.getInfo("f1", user("reader"))).isInstanceOf(ResponseStatusException.class);
        verify(files, never()).download(anyString());
        verify(files, never()).getInfo(anyString());
    }
    @Test void onlyAnAdminRoleIsAskedAsModerator() {
        var admin = new UsernamePasswordAuthenticationToken("boss", "n/a",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")));
        when(roadmap.canAccessCommunityFile("f1", "boss", true)).thenReturn(answer(true, true));
        authorize(plain("owner"), admin);
        verify(roadmap).canAccessCommunityFile("f1", "boss", true);

        when(roadmap.canAccessCommunityFile("f1", "teacher", false)).thenReturn(answer(false, true));
        var teacher = new UsernamePasswordAuthenticationToken("teacher", "n/a",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_TEACHER")));
        assertThatThrownBy(() -> authorize(plain("owner"), teacher)).isInstanceOf(ResponseStatusException.class);
        verify(roadmap).canAccessCommunityFile("f1", "teacher", false);
    }
}
