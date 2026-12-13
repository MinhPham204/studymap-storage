package com.memap.storage.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.memap.storage.storage.IStorageBackend;
import org.junit.jupiter.api.Test;

class StorageBackendHealthIndicatorTest {
  @Test void readinessIsUpOnlyWhenSelectedBackendCheckSucceeds() {
    IStorageBackend backend = mock(IStorageBackend.class);
    var indicator = new StorageBackendHealthIndicator(backend);

    assertThat(indicator.health().getStatus().getCode()).isEqualTo("UP");
    verify(backend).checkAvailability();

    doThrow(new IllegalStateException("offline")).when(backend).checkAvailability();
    assertThat(indicator.health().getStatus().getCode()).isEqualTo("DOWN");
  }
}
