package com.memap.storage.storage;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * Interface for storage backend operations.
 * Implementations can provide different storage mechanisms (local filesystem,
 * cloud storage, etc.)
 */
public interface IStorageBackend {

  /**
   * Store a file and return its storage path.
   *
   * @param file the multipart file to store
   * @return the relative storage path where the file was stored
   */
  String store(MultipartFile file);

  /**
   * Load a file as a Resource.
   *
   * @param storagePath the relative storage path
   * @return the file as a Resource
   */
  Resource load(String storagePath);

  /**
   * Load only bytes [offset, offset + length) of a file. The default skips to the offset and
   * limits the stream; backends with native range reads override it.
   */
  default Resource loadRange(String storagePath, long offset, long length) {
    try {
      java.io.InputStream input = load(storagePath).getInputStream();
      try {
        input.skipNBytes(offset);
      } catch (java.io.IOException | RuntimeException failure) {
        input.close();
        throw failure;
      }
      return new org.springframework.core.io.InputStreamResource(new RangeInputStream(input, length));
    } catch (java.io.IOException e) {
      throw new com.memap.storage.exception.AppException(
          com.memap.storage.exception.ErrorCode.STORAGE_BACKEND_UNAVAILABLE);
    }
  }

  /** Stops after {@code length} bytes and closes the source. */
  final class RangeInputStream extends java.io.FilterInputStream {
    private long remaining;

    RangeInputStream(java.io.InputStream in, long length) {
      super(in);
      this.remaining = length;
    }

    @Override
    public int read() throws java.io.IOException {
      if (remaining <= 0) return -1;
      int value = super.read();
      if (value >= 0) remaining--;
      return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws java.io.IOException {
      if (remaining <= 0) return -1;
      int count = super.read(buffer, offset, (int) Math.min(length, remaining));
      if (count > 0) remaining -= count;
      return count;
    }

    @Override
    public boolean markSupported() {
      return false;
    }
  }

  /**
   * Delete a file from storage.
   *
   * @param storagePath the relative storage path
   * @return true if deletion was successful, false if file didn't exist
   */
  boolean delete(String storagePath);

  /** Checks object presence without opening or modifying the stored bytes. */
  boolean exists(String storagePath);

  /** Enumerates relative keys for read-only integrity inventory. */
  default java.util.Set<String> listKeys() {
    throw new UnsupportedOperationException("Storage inventory is not supported by this backend");
  }

  /**
   * Initialize the storage backend.
   * Called on application startup to ensure storage is ready.
   */
  void init();

  /** Performs a non-mutating check against the backend selected by configuration. */
  default void checkAvailability() {
  }
}
