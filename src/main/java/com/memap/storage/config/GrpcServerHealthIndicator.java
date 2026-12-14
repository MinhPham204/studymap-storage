package com.memap.storage.config;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.StatusRuntimeException;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse.ServingStatus;
import io.grpc.health.v1.HealthGrpc;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("grpcServer")
public class GrpcServerHealthIndicator implements HealthIndicator {
  private final int port;
  private final ManagedChannel channel;

  public GrpcServerHealthIndicator(@Value("${grpc.server.port:9088}") int port) {
    this.port = port;
    this.channel = ManagedChannelBuilder.forAddress("127.0.0.1", port).usePlaintext().build();
  }

  @Override
  public Health health() {
    try {
      var response = HealthGrpc.newBlockingStub(channel).withDeadlineAfter(500, TimeUnit.MILLISECONDS)
          .check(HealthCheckRequest.newBuilder().build());
      if (response.getStatus() == ServingStatus.SERVING) {
        return Health.up().withDetail("grpcPort", port).withDetail("grpcStatus", response.getStatus()).build();
      }
      return Health.down().withDetail("grpcPort", port).withDetail("grpcStatus", response.getStatus()).build();
    } catch (StatusRuntimeException failure) {
      return Health.down(failure).withDetail("grpcPort", port).withDetail("grpcStatus", failure.getStatus().getCode()).build();
    }
  }

  @PreDestroy
  public void shutdownChannel() {
    channel.shutdownNow();
  }
}
