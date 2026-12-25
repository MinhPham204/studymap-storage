package com.memap.storage.grpc.server;

import com.memap.grpc.storage.FileInfoData;
import com.memap.grpc.storage.FileLookupServiceGrpc;
import com.memap.grpc.storage.GetFileInfoRequest;
import com.memap.grpc.storage.GetFileInfoResponse;
import com.memap.grpc.storage.GetFileInfosRequest;
import com.memap.grpc.storage.GetFileInfosResponse;
import com.memap.storage.dto.response.FileInfoResponse;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import com.memap.storage.service.IFileService;
import io.grpc.stub.StreamObserver;
import io.grpc.Status;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.util.StringUtils;

import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class FileGrpcService extends FileLookupServiceGrpc.FileLookupServiceImplBase {

  private final IFileService fileService;

  @Override
  public void getFileInfo(GetFileInfoRequest request, StreamObserver<GetFileInfoResponse> responseObserver) {
    String fileId = request.getFileId();
    log.debug("gRPC getFileInfo called for fileId: {}", fileId);

    try {
      GetFileInfoResponse.Builder responseBuilder = GetFileInfoResponse.newBuilder()
          .setFileId(fileId != null ? fileId : "");

      if (!StringUtils.hasText(fileId)) {
        responseBuilder.setFound(false);
      } else {
        FileInfoResponse fileInfo = fileService.getInfo(fileId);
        responseBuilder
            .setFound(true)
            .setName(defaultString(fileInfo.getName()))
            .setOriginalName(defaultString(fileInfo.getOriginalName()))
            .setContentType(defaultString(fileInfo.getContentType()))
            .setSize(fileInfo.getSize() != null ? fileInfo.getSize() : 0L)
            .setDownloadUrl(defaultString(fileInfo.getDownloadUrl()))
            .setCreatedAt(fileInfo.getCreatedAt() != null ? fileInfo.getCreatedAt().toString() : "")
            .setOwnerId(defaultString(fileService.getFileMetadata(fileId).getOwnerId()));
        responseBuilder.setVideoDurationMillis(fileInfo.getVideoDurationMillis() == null ? 0L : fileInfo.getVideoDurationMillis());
        responseBuilder.setPdfPageCount(fileInfo.getPdfPageCount() == null ? 0 : fileInfo.getPdfPageCount());
      }

      responseObserver.onNext(responseBuilder.build());
      responseObserver.onCompleted();
    } catch (AppException exception) {
      if (exception.getErrorCode() == ErrorCode.FILE_NOT_FOUND) {
        responseObserver.onNext(GetFileInfoResponse.newBuilder()
            .setFileId(fileId != null ? fileId : "")
            .setFound(false)
            .build());
        responseObserver.onCompleted();
      } else {
        Status status = grpcStatus(exception.getErrorCode());
        log.warn("gRPC GetFileInfo rejected fileId={} status={} errorCode={}", fileId, status.getCode(), exception.getErrorCode());
        responseObserver.onError(status.withDescription(exception.getErrorCode().name()).asRuntimeException());
      }
    } catch (Exception exception) {
      log.error("Error fetching file info for fileId {}: {}", fileId, exception.getMessage(), exception);
      responseObserver.onError(Status.INTERNAL.withDescription("File metadata lookup failed").withCause(exception).asRuntimeException());
    }
  }

  @Override
  public void getFileInfos(GetFileInfosRequest request, StreamObserver<GetFileInfosResponse> responseObserver) {
    List<String> fileIds = request.getFileIdsList();
    log.debug("gRPC getFileInfos called for {} fileIds", fileIds != null ? fileIds.size() : 0);

    try {
      GetFileInfosResponse.Builder responseBuilder = GetFileInfosResponse.newBuilder();

      if (fileIds != null && !fileIds.isEmpty()) {
        fileIds.stream()
            .filter(StringUtils::hasText)
            .distinct()
            .forEach(fileId -> addFileInfoIfFound(responseBuilder, fileId));
      }

      responseObserver.onNext(responseBuilder.build());
      responseObserver.onCompleted();
    } catch (Exception exception) {
      log.error("Error fetching batch file info: {}", exception.getMessage(), exception);
      responseObserver.onError(Status.INTERNAL.withDescription("Batch file metadata lookup failed").withCause(exception).asRuntimeException());
    }
  }

  private void addFileInfoIfFound(GetFileInfosResponse.Builder responseBuilder, String fileId) {
    try {
      FileInfoResponse fileInfo = fileService.getInfo(fileId);
      responseBuilder.putFiles(fileId, FileInfoData.newBuilder()
          .setFileId(fileId)
          .setName(defaultString(fileInfo.getName()))
          .setOriginalName(defaultString(fileInfo.getOriginalName()))
          .setContentType(defaultString(fileInfo.getContentType()))
          .setSize(fileInfo.getSize() != null ? fileInfo.getSize() : 0L)
          .setDownloadUrl(defaultString(fileInfo.getDownloadUrl()))
          .setCreatedAt(fileInfo.getCreatedAt() != null ? fileInfo.getCreatedAt().toString() : "")
          .setOwnerId(defaultString(fileService.getFileMetadata(fileId).getOwnerId()))
          .setVideoDurationMillis(fileInfo.getVideoDurationMillis() == null ? 0L : fileInfo.getVideoDurationMillis())
          .setPdfPageCount(fileInfo.getPdfPageCount() == null ? 0 : fileInfo.getPdfPageCount())
          .build());
    } catch (AppException exception) {
      if (exception.getErrorCode() == ErrorCode.FILE_NOT_FOUND) {
        log.debug("File metadata not found for fileId {}", fileId);
        return;
      }
      throw exception;
    }
  }

  private Status grpcStatus(ErrorCode errorCode) {
    return switch (errorCode) {
      case UNAUTHENTICATED, TOKEN_EXPIRED, INVALID_TOKEN -> Status.UNAUTHENTICATED;
      case ACCESS_DENIED, FORBIDDEN, INSUFFICIENT_PERMISSIONS -> Status.PERMISSION_DENIED;
      case STORAGE_BACKEND_UNAVAILABLE, ROADMAP_SERVICE_UNAVAILABLE -> Status.UNAVAILABLE;
      case FILE_NOT_FOUND -> Status.NOT_FOUND;
      default -> Status.INTERNAL;
    };
  }

  private String defaultString(String value) {
    return value != null ? value : "";
  }
}
