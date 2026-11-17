package com.memap.storage.service.impl;

import com.memap.grpc.roadmap.ValidateRoadmapStorageContextResponse;
import com.memap.storage.config.StorageConfig;
import com.memap.storage.dto.response.FileInfoResponse;
import com.memap.storage.dto.response.FileUploadResponse;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.entity.RoadmapStorage;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import com.memap.storage.model.RoadmapStorageUsageItem;
import com.memap.storage.model.RoadmapStorageUsageSummary;
import com.memap.storage.repository.FileMetadataRepository;
import com.memap.storage.repository.RoadmapStorageRepository;
import com.memap.storage.service.CommunityUploadPolicy;
import com.memap.storage.service.IFileService;
import com.memap.storage.service.RoadmapStorageService;
import com.memap.storage.storage.IStorageBackend;
import com.memap.storage.util.ChecksumUtil;
import com.memap.storage.util.Mp4DurationReader;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class FileServiceImpl implements IFileService {

  FileMetadataRepository fileMetadataRepository;
  IStorageBackend storageBackend;
  StorageConfig storageConfig;
  RoadmapGrpcClient roadmapGrpcClient;
  RoadmapStorageService roadmapStorageService;

  @Override
  public FileUploadResponse upload(MultipartFile file, String customName) {
    return upload(file, customName, null, null);
  }

  @Override
  public FileUploadResponse upload(MultipartFile file, String customName, String roadmapId, String roadmapAssetType) {
    return upload(file, customName, roadmapId, roadmapAssetType, null);
  }

  @Override
  public FileUploadResponse upload(MultipartFile file, String customName, String roadmapId, String roadmapAssetType,
      String purpose) {
    if (file.isEmpty()) {
      throw new AppException(ErrorCode.FILE_UPLOAD_FAILED);
    }
    CommunityUploadPolicy.validate(file, roadmapId, purpose);

    String currentUserId = getCurrentUserId();
    String normalizedRoadmapId = StringUtils.hasText(roadmapId) ? roadmapId : null;
    String normalizedRoadmapAssetType = StringUtils.hasText(roadmapAssetType) ? roadmapAssetType : null;

    // Validate roadmap context via gRPC when a roadmapId is provided
    String roadmapOwnerId = null;
    String reservedPeriodId = null;
    String quotaOperationId = java.util.UUID.randomUUID().toString();
    if (normalizedRoadmapId != null) {
      ValidateRoadmapStorageContextResponse grpcResponse = roadmapGrpcClient
          .validateRoadmapStorageContext(normalizedRoadmapId, currentUserId);

      if (!grpcResponse.getFound()) {
        throw new AppException(ErrorCode.ROADMAP_NOT_FOUND);
      }
      if (!grpcResponse.getAllowed()) {
        throw new AppException(ErrorCode.ROADMAP_ACCESS_DENIED);
      }
      roadmapOwnerId = StringUtils.hasText(grpcResponse.getRoadmapOwnerId())
          ? grpcResponse.getRoadmapOwnerId()
          : null;
      if(roadmapOwnerId != null) {
        // update roadmap storage
        reservedPeriodId = roadmapStorageService.uploadRoadmapFile(file, normalizedRoadmapId, roadmapOwnerId,
            quotaOperationId);
      }
    }

    String originalName = StringUtils.hasText(customName)
        ? customName
        : (file.getOriginalFilename() != null ? file.getOriginalFilename() : "unknown");

    String storagePath = null;
    try {
    String md5Checksum;
    try {
      md5Checksum = ChecksumUtil.computeMd5(file.getInputStream());
    } catch (IOException e) {
      throw new AppException(ErrorCode.FILE_UPLOAD_FAILED);
    }

    Long videoDurationMillis = null;
    if ("video/mp4".equalsIgnoreCase(file.getContentType())) {
      try (var input = file.getInputStream()) {
        videoDurationMillis = Mp4DurationReader.readMillis(input);
      } catch (IOException malformed) {
        log.warn("MP4 duration could not be extracted for upload; video gate will be unavailable");
      }
    }

    storagePath = storageBackend.store(file);
    String storedFilename = storagePath.substring(storagePath.lastIndexOf('/') + 1);

    FileMetadata metadata = new FileMetadata();
    metadata.setName(storedFilename);
    metadata.setOriginalName(originalName);
    metadata.setContentType(file.getContentType() != null ? file.getContentType() : "application/octet-stream");
    metadata.setVideoDurationMillis(videoDurationMillis);
    metadata.setSize(file.getSize());
    metadata.setMd5Checksum(md5Checksum);
    metadata.setStoragePath(storagePath);
    metadata.setOwnerId(currentUserId);
    metadata.setRoadmapId(normalizedRoadmapId);
    metadata.setRoadmapOwnerId(roadmapOwnerId);
    metadata.setRoadmapAssetType(normalizedRoadmapAssetType);

    FileMetadata saved = fileMetadataRepository.save(metadata);
    if (normalizedRoadmapId != null && roadmapOwnerId != null && reservedPeriodId != null) {
      roadmapStorageService.commitRoadmapUpload(roadmapOwnerId, reservedPeriodId, quotaOperationId, file.getSize());
    }

    String downloadUrl = buildDownloadUrl(saved.getId());
    log.info("File uploaded: {} (original name: {}) by user: {}. Download URL: {}",
        saved.getId(), saved.getOriginalName(), currentUserId, downloadUrl);

    return FileUploadResponse.builder()
        .fileId(saved.getId())
        .name(saved.getName())
        .originalName(saved.getOriginalName())
        .contentType(saved.getContentType())
        .videoDurationMillis(saved.getVideoDurationMillis())
        .size(saved.getSize())
        .md5Checksum(saved.getMd5Checksum())
        .downloadUrl(downloadUrl)
        .createdAt(saved.getCreatedAt())
        .build();
    } catch (RuntimeException failure) {
      if (storagePath != null) {
        try { storageBackend.delete(storagePath); } catch (RuntimeException cleanupFailure) { failure.addSuppressed(cleanupFailure); }
      }
      if (normalizedRoadmapId != null && roadmapOwnerId != null) {
        try { roadmapStorageService.rollbackFailedRoadmapUpload(file.getSize(), normalizedRoadmapId,
            roadmapOwnerId, reservedPeriodId, quotaOperationId); }
        catch (RuntimeException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
      }
      throw failure;
    }
  }

  @Override
  public FileUploadResponse uploadForRoadmap(MultipartFile file, String customName,
      String roadmapId, String roadmapAssetType) {
    return upload(file, customName, roadmapId, roadmapAssetType);
  }

  @Override
  public Resource download(String fileId) {
    FileMetadata metadata = getFileMetadata(fileId);
    return storageBackend.load(metadata.getStoragePath());
  }

  @Override
  public Resource downloadRange(String fileId, long offset, long length) {
    FileMetadata metadata = getFileMetadata(fileId);
    return storageBackend.loadRange(metadata.getStoragePath(), offset, length);
  }

  @Override
  public FileMetadata getFileMetadata(String fileId) {
    return fileMetadataRepository.findById(fileId)
        .orElseThrow(() -> new AppException(ErrorCode.FILE_NOT_FOUND));
  }

  @Override
  public FileInfoResponse getInfo(String fileId) {
    FileMetadata metadata = getFileMetadata(fileId);
    return mapToFileInfoResponse(metadata);
  }

  @Override
  public List<FileInfoResponse> getMyFiles() {
    String currentUserId = getCurrentUserId();
    List<FileMetadata> files = fileMetadataRepository.findByOwnerIdOrderByCreatedAtDesc(currentUserId);
    return files.stream()
        .map(this::mapToFileInfoResponse)
        .toList();
  }

  @Override
  public void delete(String fileId) {
    FileMetadata metadata = getFileMetadata(fileId);

    String currentUserId = getCurrentUserId();

    // Check ownership
    if (!metadata.getOwnerId().equals(currentUserId)) {
      throw new AppException(ErrorCode.FORBIDDEN);
    }

    // Delete from filesystem
    storageBackend.delete(metadata.getStoragePath());

    // Delete metadata from database
    fileMetadataRepository.delete(metadata);

    // update roadmap storage
    Long size = metadata.getSize();
    String roadmapId = metadata.getRoadmapId();
    if(roadmapId != null) {
      roadmapStorageService.deleteRoadmapFile(size, roadmapId);
    }

    log.info("Deleted file: {} by user: {}", fileId, currentUserId);
  }

  @Override
  public void deleteInternal(String fileId) {
    FileMetadata metadata = getFileMetadata(fileId);

    storageBackend.delete(metadata.getStoragePath());
    fileMetadataRepository.delete(metadata);

    Long size = metadata.getSize();
    String roadmapId = metadata.getRoadmapId();
    if (roadmapId != null) {
      roadmapStorageService.deleteRoadmapFile(size, roadmapId);
    }

    log.info("Deleted file: {} via internal API", fileId);
  }

  @Override
  public RoadmapStorageUsageSummary getRoadmapStorageUsageSummary(String roadmapOwnerId) {
    RoadmapStorageUsageSummary summary = fileMetadataRepository.getRoadmapStorageUsageSummary(roadmapOwnerId);
    return summary != null ? summary : RoadmapStorageUsageSummary.empty();
  }

  @Override
  public List<RoadmapStorageUsageItem> getRoadmapStorageUsageItems(String roadmapOwnerId) {
    return fileMetadataRepository.findRoadmapStorageUsageItems(roadmapOwnerId);
  }

  @Override
  public RoadmapStorageUsageSummary getMyRoadmapStorageUsageSummary() {
    String currentUserId = getCurrentUserId();
    RoadmapStorageUsageSummary summary = fileMetadataRepository.getRoadmapStorageUsageSummary(currentUserId);
    return summary != null ? summary : RoadmapStorageUsageSummary.empty();
  }

  @Override
  public List<RoadmapStorageUsageItem> getMyRoadmapStorageUsageItems() {
    String currentUserId = getCurrentUserId();
    List<RoadmapStorageUsageItem> items = fileMetadataRepository.findRoadmapStorageUsageItems(currentUserId);

    List<RoadmapStorage> storages = roadmapStorageService.findAllByOwnerId(currentUserId);
    java.util.Map<String, Long> maxStorageMap = storages.stream()
        .collect(java.util.stream.Collectors.toMap(RoadmapStorage::getRoadmapId, RoadmapStorage::getMaxStorage));

    for (RoadmapStorageUsageItem item : items) {
      if (maxStorageMap.containsKey(item.getRoadmapId())) {
        item.setMaxStorage(maxStorageMap.get(item.getRoadmapId()));
      }
    }

    return items;
  }

  @Override
  public Page<FileInfoResponse> getStorageByRoadmapId(String roadmapId, String search, Pageable pageable) {
      Page<FileMetadata> fileMetadata;
      if(search == null || search.trim().isEmpty() ) {
          fileMetadata = fileMetadataRepository.findByRoadmapId(roadmapId, pageable);
      } else
          fileMetadata = fileMetadataRepository.findByRoadmapIdAndOriginalNameContainingIgnoreCase(roadmapId, search, pageable);

    return fileMetadata.map(this::mapToFileInfoResponse);
  }

  @Override
  public List<FileInfoResponse> getMyFilesByRoadmapId(String roadmapId) {
    String currentUserId = getCurrentUserId();
    return fileMetadataRepository
        .findByOwnerIdAndRoadmapIdOrderByCreatedAtDesc(currentUserId, roadmapId)
        .stream()
        .map(this::mapToFileInfoResponse)
        .toList();
  }

  private String getCurrentUserId() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || authentication.getPrincipal() == null) {
      throw new AppException(ErrorCode.UNAUTHENTICATED);
    }

    if (authentication.getPrincipal() instanceof Jwt jwt) {
      return jwt.getSubject();
    }

    throw new AppException(ErrorCode.UNAUTHENTICATED);
  }

  private String buildDownloadUrl(String fileId) {
    String prefix = storageConfig.getDownloadUrlPrefix();
    if (prefix == null || prefix.isEmpty()) {
      prefix = "";
    }
    // Remove trailing slash if present
    if (prefix.endsWith("/")) {
      prefix = prefix.substring(0, prefix.length() - 1);
    }
    return prefix + "/file/" + fileId + "/download";
  }

  private FileInfoResponse mapToFileInfoResponse(FileMetadata metadata) {
    return FileInfoResponse.builder()
        .fileId(metadata.getId())
        .name(metadata.getName())
        .originalName(metadata.getOriginalName())
        .contentType(metadata.getContentType())
        .videoDurationMillis(metadata.getVideoDurationMillis())
        .size(metadata.getSize())
        .md5Checksum(metadata.getMd5Checksum())
        .downloadUrl(buildDownloadUrl(metadata.getId()))
        .createdAt(metadata.getCreatedAt())
        .build();
  }
}
