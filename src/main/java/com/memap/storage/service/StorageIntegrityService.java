package com.memap.storage.service;

import com.memap.storage.entity.FileMetadata;
import com.memap.storage.repository.FileMetadataRepository;
import com.memap.storage.storage.IStorageBackend;
import com.memap.storage.storage.StorageObjectKey;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StorageIntegrityService {
  private static final int MAX_DETAIL_ROWS = 500;
  private final FileMetadataRepository metadataRepository;
  private final IStorageBackend storageBackend;

  public Report inspect(int limit) {
    if (limit < 1 || limit > MAX_DETAIL_ROWS) throw new IllegalArgumentException("limit must be between 1 and 500");
    List<FileMetadata> metadata = metadataRepository.findAll();
    Set<String> metadataKeys = new HashSet<>();
    metadata.stream().map(FileMetadata::getStoragePath).filter(java.util.Objects::nonNull).forEach(metadataKeys::add);
    Set<String> objectKeys;
    try {
      objectKeys = storageBackend.listKeys();
    } catch (RuntimeException unavailable) {
      List<Row> unknown = metadata.stream().limit(limit)
          .map(file -> new Row(file.getId(), file.getStoragePath(), Status.UNVERIFIABLE, file.getSize(), null,
              file.getMd5Checksum(), null)).toList();
      return new Report(Instant.now(), "UNAVAILABLE", unknown, List.of(), metadata.size() > limit);
    }

    List<Row> rows = new ArrayList<>();
    for (FileMetadata file : metadata.stream().limit(limit).toList()) {
      String key = file.getStoragePath();
      try {
        StorageObjectKey.validate(key);
      } catch (RuntimeException invalidKey) {
        rows.add(new Row(file.getId(), key, Status.INVALID_KEY, file.getSize(), null, file.getMd5Checksum(), null));
        continue;
      }
      if (!objectKeys.contains(key)) {
        rows.add(new Row(file.getId(), key, Status.MISSING_OBJECT, file.getSize(), null, file.getMd5Checksum(), null));
        continue;
      }
      try (InputStream input = storageBackend.load(key).getInputStream()) {
        var digest = java.security.MessageDigest.getInstance("MD5");
        byte[] buffer = new byte[64 * 1024];
        long actualSize = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
          digest.update(buffer, 0, count);
          actualSize += count;
        }
        String checksum = java.util.HexFormat.of().formatHex(digest.digest());
        Status status = file.getSize() != null && file.getSize() != actualSize ? Status.SIZE_MISMATCH
            : file.getMd5Checksum() != null && !file.getMd5Checksum().equalsIgnoreCase(checksum)
                ? Status.CHECKSUM_MISMATCH : Status.VALID;
        rows.add(new Row(file.getId(), key, status, file.getSize(), actualSize,
            file.getMd5Checksum(), checksum));
      } catch (RuntimeException | java.io.IOException | java.security.NoSuchAlgorithmException failure) {
        rows.add(new Row(file.getId(), key, Status.UNVERIFIABLE, file.getSize(), null, file.getMd5Checksum(), null));
      }
    }
    List<String> orphans = objectKeys.stream().filter(key -> !metadataKeys.contains(key)).sorted().toList();
    return new Report(Instant.now(), "AVAILABLE", rows, orphans, metadata.size() > limit);
  }

  public enum Status { VALID, MISSING_OBJECT, ORPHAN_OBJECT, SIZE_MISMATCH, CHECKSUM_MISMATCH, INVALID_KEY, UNVERIFIABLE }
  public record Row(String fileId, String storagePath, Status status, Long expectedSize, Long actualSize,
                    String expectedMd5, String actualMd5) {}
  public record Report(Instant checkedAt, String backendStatus, List<Row> files, List<String> orphanObjectKeys,
                       boolean truncated) {}
}
