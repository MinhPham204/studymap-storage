package com.memap.storage.config;

import com.memap.storage.storage.IStorageBackend;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("storageBackend")
@RequiredArgsConstructor
public class StorageBackendHealthIndicator implements HealthIndicator {
  private final IStorageBackend storageBackend;

  @Override
  public Health health() {
    try {
      storageBackend.checkAvailability();
      return Health.up().withDetail("backend", storageBackend.getClass().getSimpleName()).build();
    } catch (RuntimeException unavailable) {
      return Health.down().withDetail("backend", storageBackend.getClass().getSimpleName())
          .withDetail("reason", "selected storage backend is unavailable").build();
    }
  }
}
