package com.memap.storage.grpc.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.memap.storage.config.GrpcServerHealthIndicator;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse.ServingStatus;
import io.grpc.health.v1.HealthGrpc;
import io.grpc.protobuf.services.HealthStatusManager;
import java.util.concurrent.TimeUnit;
import net.devh.boot.grpc.server.event.GrpcServerShutdownEvent;
import net.devh.boot.grpc.server.event.GrpcServerStartedEvent;
import net.devh.boot.grpc.server.serverfactory.GrpcServerLifecycle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GrpcServerReadinessTest {
  private HealthStatusManager statusManager;
  private Server server;
  private GrpcServerHealthIndicator indicator;
  private GrpcServerReadinessLifecycle lifecycle;

  @BeforeEach
  void setUp() throws Exception {
    statusManager = new HealthStatusManager();
    statusManager.setStatus("", ServingStatus.NOT_SERVING);
    server = ServerBuilder.forPort(0).addService(statusManager.getHealthService()).build().start();
    indicator = new GrpcServerHealthIndicator(server.getPort());
    lifecycle = new GrpcServerReadinessLifecycle(statusManager);
  }

  @AfterEach
  void tearDown() throws Exception {
    indicator.shutdownChannel();
    server.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
  }

  @Test
  void readinessTracksGrpcServerLifecycleAndRealHealthRpc() {
    assertThat(indicator.health().getStatus().getCode()).isEqualTo("DOWN");

    lifecycle.onGrpcStarted(new GrpcServerStartedEvent(mock(GrpcServerLifecycle.class), mock(Server.class),
        "127.0.0.1", server.getPort()));
    assertThat(indicator.health().getStatus().getCode()).isEqualTo("UP");
    var probeChannel = io.grpc.ManagedChannelBuilder.forAddress("127.0.0.1", server.getPort()).usePlaintext().build();
    assertThat(HealthGrpc.newBlockingStub(probeChannel).check(HealthCheckRequest.newBuilder().build()).getStatus())
        .isEqualTo(ServingStatus.SERVING);
    probeChannel.shutdownNow();

    lifecycle.onGrpcShutdown(new GrpcServerShutdownEvent(mock(GrpcServerLifecycle.class), mock(Server.class)));
    assertThat(indicator.health().getStatus().getCode()).isEqualTo("DOWN");
  }

  @Test
  void startupDefaultsToNotServingUntilGrpcServerStartedEvent() {
    statusManager.setStatus("", ServingStatus.SERVING);
    lifecycle.markNotServingUntilGrpcStarts();
    assertThat(indicator.health().getStatus().getCode()).isEqualTo("DOWN");
  }
}
