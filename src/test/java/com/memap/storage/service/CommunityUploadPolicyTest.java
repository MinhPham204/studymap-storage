package com.memap.storage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.memap.storage.controller.FileController;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

/** add-community-reply-images-and-post-clips task 1.5: purpose=COMMUNITY limits, nothing changes without a purpose. */
class CommunityUploadPolicyTest {
    private static final long MB = 1024L * 1024;

    private static MultipartFile file(String type, long size) {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getContentType()).thenReturn(type);
        when(file.getSize()).thenReturn(size);
        return file;
    }
    private static void reason(MultipartFile file, String roadmapId, String purpose, String reason) {
        assertThatThrownBy(() -> CommunityUploadPolicy.validate(file, roadmapId, purpose))
                .isInstanceOf(AppException.class)
                .satisfies(e -> {
                    assertThat(((AppException) e).getErrorCode()).isEqualTo(ErrorCode.FILE_PURPOSE_REJECTED);
                    assertThat(((AppException) e).getDetail()).isEqualTo(reason);
                    assertThat(e.getMessage()).contains(reason);
                });
    }

    @Test void validImagesAndClipsPassAtTheirLimits() {
        assertThatCode(() -> {
            CommunityUploadPolicy.validate(file("image/png", 5 * MB), null, "COMMUNITY");
            CommunityUploadPolicy.validate(file("image/jpeg", 1), "", "COMMUNITY");
            CommunityUploadPolicy.validate(file("image/webp", MB), null, " COMMUNITY ");
            CommunityUploadPolicy.validate(file("video/mp4", 50 * MB), null, "COMMUNITY");
            CommunityUploadPolicy.validate(file("VIDEO/MP4", MB), null, "COMMUNITY");
        }).doesNotThrowAnyException();
    }
    @Test void oversizedFilesAreRejectedBySizeActuallyReceived() {
        reason(file("image/png", 6 * MB), null, "COMMUNITY", "TOO_LARGE");
        reason(file("image/jpeg", 5 * MB + 1), null, "COMMUNITY", "TOO_LARGE");
        reason(file("video/mp4", 60 * MB), null, "COMMUNITY", "TOO_LARGE");
    }
    @Test void otherTypesAreRejected() {
        reason(file("application/pdf", MB), null, "COMMUNITY", "TYPE");
        reason(file("video/webm", MB), null, "COMMUNITY", "TYPE");
        reason(file("image/svg+xml", 10), null, "COMMUNITY", "TYPE");
        reason(file("image/gif", 10), null, "COMMUNITY", "TYPE");
        reason(file(null, 10), null, "COMMUNITY", "TYPE");
    }
    @Test void unknownPurposesAndRoadmapIdsAreRejected() {
        reason(file("image/png", 10), null, "AVATAR", "PURPOSE");
        reason(file("image/png", 10), null, "community", "PURPOSE");
        reason(file("image/png", 10), "r1", "COMMUNITY", "ROADMAP");
    }
    @Test void withoutAPurposeNothingIsChecked() {
        assertThatCode(() -> {
            CommunityUploadPolicy.validate(file("application/pdf", 100 * MB), null, null);
            CommunityUploadPolicy.validate(file("video/webm", 100 * MB), "r1", "");
            CommunityUploadPolicy.validate(file("video/mp4", 1000 * MB), null, "  ");
        }).doesNotThrowAnyException();
    }
    @Test void theControllerUsesTheOldCallWithoutAPurposeAndThePurposeOneWithIt() {
        var service = mock(IFileService.class);
        var controller = new FileController(service, mock(RoadmapGrpcClient.class));
        MultipartFile image = file("image/png", 10);

        controller.upload(image, null, null, null, null);
        verify(service).upload(image, null, null, null);

        controller.upload(image, "n", null, null, "COMMUNITY");
        verify(service).upload(eq(image), eq("n"), eq(null), eq(null), eq("COMMUNITY"));
    }
}
