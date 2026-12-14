package com.memap.storage.grpc.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.memap.grpc.storage.GetFileInfoRequest;
import com.memap.grpc.storage.GetFileInfoResponse;
import com.memap.storage.dto.response.FileInfoResponse;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import com.memap.storage.service.IFileService;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FileGrpcServiceTest {
  private IFileService fileService;
  private FileGrpcService service;

  @BeforeEach
  void setUp() {
    fileService = mock(IFileService.class);
    service = new FileGrpcService(fileService);
  }

  @Test
  void returnsMetadataAndPdfPageCountWhenRecordExists() {
    FileInfoResponse response = FileInfoResponse.builder().fileId("pdf-1").contentType("application/pdf")
        .size(4096L).pdfPageCount(12).build();
    FileMetadata metadata = new FileMetadata();
    metadata.setOwnerId("owner-1");
    when(fileService.getInfo("pdf-1")).thenReturn(response);
    when(fileService.getFileMetadata("pdf-1")).thenReturn(metadata);
    AtomicReference<GetFileInfoResponse> result = new AtomicReference<>();
    AtomicReference<Throwable> error = new AtomicReference<>();

    service.getFileInfo(GetFileInfoRequest.newBuilder().setFileId("pdf-1").build(), observer(result, error));

    assertThat(error.get()).isNull();
    assertThat(result.get().getFound()).isTrue();
    assertThat(result.get().getPdfPageCount()).isEqualTo(12);
    assertThat(result.get().getOwnerId()).isEqualTo("owner-1");
  }

  @Test
  void confirmedMissingMetadataRemainsFoundFalse() {
    when(fileService.getInfo("missing")).thenThrow(new AppException(ErrorCode.FILE_NOT_FOUND));
    AtomicReference<GetFileInfoResponse> result = new AtomicReference<>();
    AtomicReference<Throwable> error = new AtomicReference<>();

    service.getFileInfo(GetFileInfoRequest.newBuilder().setFileId("missing").build(), observer(result, error));

    assertThat(error.get()).isNull();
    assertThat(result.get().getFound()).isFalse();
  }

  @Test
  void unexpectedMetadataFailureIsInternalInsteadOfMissing() {
    when(fileService.getInfo("broken")).thenThrow(new IllegalStateException("database unavailable"));
    AtomicReference<GetFileInfoResponse> result = new AtomicReference<>();
    AtomicReference<Throwable> error = new AtomicReference<>();

    service.getFileInfo(GetFileInfoRequest.newBuilder().setFileId("broken").build(), observer(result, error));

    assertThat(result.get()).isNull();
    assertThat(error.get()).isInstanceOf(StatusRuntimeException.class);
    assertThat(((StatusRuntimeException) error.get()).getStatus().getCode()).isEqualTo(Status.Code.INTERNAL);
  }

  @Test
  void explicitPermissionFailureIsNotReportedAsMissing() {
    when(fileService.getInfo("denied")).thenThrow(new AppException(ErrorCode.ACCESS_DENIED));
    AtomicReference<GetFileInfoResponse> result = new AtomicReference<>();
    AtomicReference<Throwable> error = new AtomicReference<>();

    service.getFileInfo(GetFileInfoRequest.newBuilder().setFileId("denied").build(), observer(result, error));

    assertThat(result.get()).isNull();
    assertThat(((StatusRuntimeException) error.get()).getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED);
  }

  @Test
  void authenticationAndBackendFailuresHaveDistinctGrpcStatuses() {
    assertGrpcStatus("unauthenticated", ErrorCode.UNAUTHENTICATED, Status.Code.UNAUTHENTICATED);
    assertGrpcStatus("backend-unavailable", ErrorCode.STORAGE_BACKEND_UNAVAILABLE, Status.Code.UNAVAILABLE);
  }

  private void assertGrpcStatus(String fileId, ErrorCode errorCode, Status.Code expectedStatus) {
    when(fileService.getInfo(fileId)).thenThrow(new AppException(errorCode));
    AtomicReference<GetFileInfoResponse> result = new AtomicReference<>();
    AtomicReference<Throwable> error = new AtomicReference<>();

    service.getFileInfo(GetFileInfoRequest.newBuilder().setFileId(fileId).build(), observer(result, error));

    assertThat(result.get()).isNull();
    assertThat(error.get()).isInstanceOf(StatusRuntimeException.class);
    assertThat(((StatusRuntimeException) error.get()).getStatus().getCode()).isEqualTo(expectedStatus);
  }

  private StreamObserver<GetFileInfoResponse> observer(
      AtomicReference<GetFileInfoResponse> result, AtomicReference<Throwable> error) {
    return new StreamObserver<>() {
      @Override public void onNext(GetFileInfoResponse value) { result.set(value); }
      @Override public void onError(Throwable failure) { error.set(failure); }
      @Override public void onCompleted() { }
    };
  }
}
