package com.memap.storage.service;

import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import java.util.Locale;
import java.util.Map;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * Opt-in upload limits for Community media (purpose=COMMUNITY). Uploads without a purpose are not
 * affected. The size is the size actually received, never a client-supplied header.
 */
public final class CommunityUploadPolicy {
  public static final String PURPOSE = "COMMUNITY";
  public static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
  public static final long MAX_CLIP_BYTES = 50L * 1024 * 1024;
  private static final Map<String, Long> LIMITS = Map.of(
      "image/png", MAX_IMAGE_BYTES,
      "image/jpeg", MAX_IMAGE_BYTES,
      "image/webp", MAX_IMAGE_BYTES,
      "video/mp4", MAX_CLIP_BYTES);

  private CommunityUploadPolicy() {}

  /** Throws FILE_PURPOSE_REJECTED (400) when the file may not be stored for this purpose. */
  public static void validate(MultipartFile file, String roadmapId, String purpose) {
    if (!StringUtils.hasText(purpose)) return;
    if (!PURPOSE.equals(purpose.trim())) throw new AppException(ErrorCode.FILE_PURPOSE_REJECTED, "PURPOSE");
    if (StringUtils.hasText(roadmapId)) throw new AppException(ErrorCode.FILE_PURPOSE_REJECTED, "ROADMAP");
    String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT).trim();
    Long limit = LIMITS.get(type);
    if (limit == null) throw new AppException(ErrorCode.FILE_PURPOSE_REJECTED, "TYPE");
    if (file.getSize() > limit) throw new AppException(ErrorCode.FILE_PURPOSE_REJECTED, "TOO_LARGE");
  }
}
