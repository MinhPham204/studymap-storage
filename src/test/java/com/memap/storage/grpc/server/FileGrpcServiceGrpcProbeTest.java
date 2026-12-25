package com.memap.storage.grpc.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.memap.grpc.storage.FileLookupServiceGrpc;
import com.memap.grpc.storage.GetFileInfoRequest;
import com.memap.storage.dto.response.FileInfoResponse;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import com.memap.storage.service.IFileService;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import lombok.extern.slf4j.Slf4j;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@Slf4j
class FileGrpcServiceGrpcProbeTest {
  private IFileService fileService;
  private Server server;
  private ManagedChannel channel;
  private FileLookupServiceGrpc.FileLookupServiceBlockingStub stub;

  @BeforeEach
  void setUp() throws Exception {
    fileService = mock(IFileService.class);
    FileInfoResponse info = FileInfoResponse.builder().fileId("isolated-pdf").contentType("application/pdf")
        .size(4096L).pdfPageCount(12).build();
    FileMetadata metadata = new FileMetadata();
    metadata.setOwnerId("isolated-owner");
    when(fileService.getInfo("isolated-pdf")).thenReturn(info);
    when(fileService.getFileMetadata("isolated-pdf")).thenReturn(metadata);
    when(fileService.getInfo("missing")).thenThrow(new AppException(ErrorCode.FILE_NOT_FOUND));
    when(fileService.getInfo("internal")).thenThrow(new IllegalStateException("isolated metadata store failure"));
    when(fileService.getInfo("denied")).thenThrow(new AppException(ErrorCode.ACCESS_DENIED));
    server = ServerBuilder.forPort(0).addService(new FileGrpcService(fileService)).build().start();
    channel = ManagedChannelBuilder.forAddress("127.0.0.1", server.getPort()).usePlaintext().build();
    stub = FileLookupServiceGrpc.newBlockingStub(channel);
  }

  @AfterEach
  void tearDown() throws Exception {
    if (channel != null) channel.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
    if (server != null) server.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
  }

  @Test
  void actualGrpcGetFileInfoReturnsTestOwnedPdfMetadata() {
    long startedAt = System.nanoTime();
    var response = stub.withDeadlineAfter(1500, TimeUnit.MILLISECONDS)
        .getFileInfo(GetFileInfoRequest.newBuilder().setFileId("isolated-pdf").build());
    long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

    assertThat(response.getFound()).isTrue();
    assertThat(response.getOwnerId()).isEqualTo("isolated-owner");
    assertThat(response.getPdfPageCount()).isEqualTo(12);
    assertThat(elapsedMillis).isLessThan(1500);
    log.info("Isolated Storage GetFileInfo gRPC server probe: latencyMs={} result=OK fileId=isolated-pdf", elapsedMillis);
  }

  @Test
  void onlyConfirmedAbsenceIsFoundFalse() {
    var response = stub.getFileInfo(GetFileInfoRequest.newBuilder().setFileId("missing").build());
    assertThat(response.getFound()).isFalse();
  }

  @Test
  void dependencyAndPermissionFailuresKeepTheirGrpcStatus() {
    assertStatus("internal", Status.Code.INTERNAL);
    assertStatus("denied", Status.Code.PERMISSION_DENIED);
  }

  private void assertStatus(String fileId, Status.Code code) {
    assertThatThrownBy(() -> stub.getFileInfo(GetFileInfoRequest.newBuilder().setFileId(fileId).build()))
        .isInstanceOf(StatusRuntimeException.class)
        .satisfies(failure -> assertThat(((StatusRuntimeException) failure).getStatus().getCode()).isEqualTo(code));
  }
}
