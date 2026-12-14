package com.memap.storage.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import org.junit.jupiter.api.Test;

class StorageObjectKeyTest {
  @Test void acceptsCurrentDateBasedRelativeKey() {
    assertThat(StorageObjectKey.validate("2026/11/abc-123.pdf")).isEqualTo("2026/11/abc-123.pdf");
  }

  @Test void rejectsAbsoluteAndTraversalKeys() {
    for (String key : new String[] {"/etc/passwd", "C:/secret", "../outside", "2026/../secret", "a\\b", "a//b"}) {
      assertThatThrownBy(() -> StorageObjectKey.validate(key)).isInstanceOf(AppException.class)
          .satisfies(e -> assertThat(((AppException) e).getErrorCode()).isEqualTo(ErrorCode.INVALID_STORAGE_KEY));
    }
  }
}
