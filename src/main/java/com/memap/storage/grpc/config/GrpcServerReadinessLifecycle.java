package com.memap.storage.grpc.config;

import io.grpc.health.v1.HealthCheckResponse.ServingStatus;
import io.grpc.protobuf.services.HealthStatusManager;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.event.GrpcServerShutdownEvent;
import net.devh.boot.grpc.server.event.GrpcServerStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class GrpcServerReadinessLifecycle {
  private final HealthStatusManager healthStatusManager;

  @PostConstruct
  void markNotServingUntilGrpcStarts() {
    healthStatusManager.setStatus("", ServingStatus.NOT_SERVING);
  }

  @EventListener
  void onGrpcStarted(GrpcServerStartedEvent event) {
    healthStatusManager.setStatus("", ServingStatus.SERVING);
    log.info("gRPC readiness is SERVING address={} port={}", event.getAddress(), event.getPort());
  }

  @EventListener
  void onGrpcShutdown(GrpcServerShutdownEvent event) {
    healthStatusManager.setStatus("", ServingStatus.NOT_SERVING);
    log.info("gRPC readiness is NOT_SERVING");
  }
}
