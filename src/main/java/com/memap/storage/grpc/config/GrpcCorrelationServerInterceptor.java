package com.memap.storage.grpc.config;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.ForwardingServerCall;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.interceptor.GrpcGlobalServerInterceptor;

@Slf4j
@GrpcGlobalServerInterceptor
public final class GrpcCorrelationServerInterceptor implements ServerInterceptor {
  private static final Metadata.Key<String> CORRELATION_ID = Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);
  static final Context.Key<String> CONTEXT_CORRELATION_ID = Context.key("correlationId");

  @Override
  public <RequestT, ResponseT> ServerCall.Listener<RequestT> interceptCall(
      ServerCall<RequestT, ResponseT> call, Metadata headers, ServerCallHandler<RequestT, ResponseT> next) {
    String candidate = headers.get(CORRELATION_ID);
    String correlationId = candidate != null && candidate.matches("[A-Za-z0-9._-]{1,64}")
        ? candidate : UUID.randomUUID().toString();
    long startedAtNanos = System.nanoTime();
    ServerCall<RequestT, ResponseT> loggingCall = new ForwardingServerCall.SimpleForwardingServerCall<>(call) {
      @Override
      public void close(Status status, Metadata trailers) {
        log.info("gRPC server call method={} correlationId={} durationMs={} status={}",
            call.getMethodDescriptor().getFullMethodName(), correlationId,
            (System.nanoTime() - startedAtNanos) / 1_000_000, status.getCode());
        super.close(status, trailers);
      }
    };
    return Contexts.interceptCall(Context.current().withValue(CONTEXT_CORRELATION_ID, correlationId),
        loggingCall, headers, next);
  }
}
