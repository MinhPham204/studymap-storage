package com.memap.storage.grpc.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.memap.grpc.roadmap.CanAccessRoadmapFileRequest;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import com.memap.grpc.roadmap.RoadmapLookupServiceGrpc;
import com.memap.grpc.roadmap.ValidateRoadmapStorageContextRequest;
import com.memap.grpc.roadmap.ValidateRoadmapStorageContextResponse;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import com.memap.storage.grpc.config.GrpcCorrelationClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@Slf4j
class RoadmapGrpcClientProbeTest {
  private Server server;
  private ManagedChannel channel;
  private RoadmapGrpcClientImpl client;
  private AtomicReference<String> correlationId;

  @BeforeEach
  void setUp() throws Exception {
    correlationId = new AtomicReference<>();
    startServer(validRoadmapService());
    channel = ManagedChannelBuilder.forAddress("127.0.0.1", server.getPort()).usePlaintext().build();
    var intercepted = io.grpc.ClientInterceptors.intercept(channel, new GrpcCorrelationClientInterceptor());
    client = new RoadmapGrpcClientImpl(1500);
    client.setRoadmapStub(RoadmapLookupServiceGrpc.newBlockingStub(intercepted));
  }

  @AfterEach
  void tearDown() throws Exception {
    if (channel != null) channel.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
    if (server != null) server.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
  }

  @Test
  void storageToRoadmapGrpcProbeReturnsVerifiedDecisionAndCorrelatesCall() {
    var startedAt = System.nanoTime();
    ValidateRoadmapStorageContextResponse context = client.validateRoadmapStorageContext("roadmap-1", "teacher-1");
    CanAccessRoadmapFileResponse access = client.canAccessRoadmapFile("roadmap-1", "file-1", "teacher-1");
    long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

    assertThat(context.getFound()).isTrue();
    assertThat(context.getAllowed()).isTrue();
    assertThat(access.getVerified()).isTrue();
    assertThat(access.getAllowed()).isTrue();
    assertThat(correlationId.get()).matches("[A-Fa-f0-9-]{36}");
    assertThat(elapsedMillis).isLessThan(1500);
    log.info("Isolated Storage->Roadmap gRPC probe: latencyMs={} result=OK correlationId={}",
        elapsedMillis, correlationId.get());
  }

  @Test
  void verifiedDenyRemainsDistinctFromTransportFailure() throws Exception {
    restartServer(new RoadmapLookupServiceGrpc.RoadmapLookupServiceImplBase() {
      @Override public void canAccessRoadmapFile(CanAccessRoadmapFileRequest request,
          StreamObserver<CanAccessRoadmapFileResponse> observer) {
        observer.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(true).setScope("NONE").build());
        observer.onCompleted();
      }
    });

    CanAccessRoadmapFileResponse denied = client.canAccessRoadmapFile("roadmap-1", "file-1", "student-1");

    assertThat(denied.getAllowed()).isFalse();
    assertThat(denied.getVerified()).isTrue();
  }

  @Test
  void storageContextTransportFailureIsNotReturnedAsRoadmapMissing() throws Exception {
    restartServer(new RoadmapLookupServiceGrpc.RoadmapLookupServiceImplBase() {
      @Override public void validateRoadmapStorageContext(ValidateRoadmapStorageContextRequest request,
          StreamObserver<ValidateRoadmapStorageContextResponse> observer) {
        observer.onError(Status.INTERNAL.asRuntimeException());
      }
    });

    assertThatThrownBy(() -> client.validateRoadmapStorageContext("roadmap-1", "teacher-1"))
        .isInstanceOf(AppException.class)
        .extracting("errorCode").isEqualTo(ErrorCode.ROADMAP_SERVICE_UNAVAILABLE);
  }

  @Test
  void roadmapChannelReconnectsAfterServerRestart() throws Exception {
    restartServer(validRoadmapService());

    ValidateRoadmapStorageContextResponse response = client.validateRoadmapStorageContext("roadmap-1", "teacher-1");

    assertThat(response.getFound()).isTrue();
    assertThat(response.getAllowed()).isTrue();
  }

  private RoadmapLookupServiceGrpc.RoadmapLookupServiceImplBase validRoadmapService() {
    return new RoadmapLookupServiceGrpc.RoadmapLookupServiceImplBase() {
      @Override public void validateRoadmapStorageContext(ValidateRoadmapStorageContextRequest request,
          StreamObserver<ValidateRoadmapStorageContextResponse> observer) {
        observer.onNext(ValidateRoadmapStorageContextResponse.newBuilder().setFound(true).setAllowed(true)
            .setRoadmapId(request.getRoadmapId()).setUserId(request.getUserId()).setRoadmapOwnerId("owner-1").build());
        observer.onCompleted();
      }

      @Override public void canAccessRoadmapFile(CanAccessRoadmapFileRequest request,
          StreamObserver<CanAccessRoadmapFileResponse> observer) {
        observer.onNext(CanAccessRoadmapFileResponse.newBuilder().setAllowed(true).setVerified(true).setScope("DRAFT").build());
        observer.onCompleted();
      }
    };
  }

  private void startServer(RoadmapLookupServiceGrpc.RoadmapLookupServiceImplBase service) throws Exception {
    server = ServerBuilder.forPort(0)
        .addService(io.grpc.ServerInterceptors.intercept(service, new ServerInterceptor() {
          private final Metadata.Key<String> key = Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);
          @Override public <RequestT, ResponseT> ServerCall.Listener<RequestT> interceptCall(ServerCall<RequestT, ResponseT> call,
              Metadata headers, ServerCallHandler<RequestT, ResponseT> next) {
            correlationId.set(headers.get(key));
            return next.startCall(call, headers);
          }
        })).build().start();
  }

  private void restartServer(RoadmapLookupServiceGrpc.RoadmapLookupServiceImplBase service) throws Exception {
    int port = server.getPort();
    server.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
    server = ServerBuilder.forPort(port).addService(service).build().start();
  }
}
