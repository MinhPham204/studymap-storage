package com.memap.storage.storage;

import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;

/** Validation shared by local paths and MinIO object names. */
public final class StorageObjectKey {
  private StorageObjectKey() {}

  public static String validate(String key) {
    if (key == null || key.isBlank() || key.startsWith("/") || key.startsWith("\\")
        || key.contains("\\") || key.contains(":") || key.chars().anyMatch(Character::isISOControl)) {
      throw new AppException(ErrorCode.INVALID_STORAGE_KEY);
    }
    for (String segment : key.split("/", -1)) {
      if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
        throw new AppException(ErrorCode.INVALID_STORAGE_KEY);
      }
    }
    return key;
  }
}
