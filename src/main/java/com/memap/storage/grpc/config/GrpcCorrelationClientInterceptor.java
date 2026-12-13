package com.memap.storage.grpc.config;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall;
import io.grpc.ForwardingClientCallListener;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class GrpcCorrelationClientInterceptor implements ClientInterceptor {
  static final Metadata.Key<String> CORRELATION_ID = Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);

  @Override
  public <RequestT, ResponseT> ClientCall<RequestT, ResponseT> interceptCall(
      MethodDescriptor<RequestT, ResponseT> method, CallOptions callOptions, Channel next) {
    String correlationId = UUID.randomUUID().toString();
    ClientCall<RequestT, ResponseT> delegate = next.newCall(method, callOptions);
    return new ForwardingClientCall.SimpleForwardingClientCall<>(delegate) {
      private long startedAtNanos;

      @Override
      public void start(Listener<ResponseT> listener, Metadata headers) {
        headers.put(CORRELATION_ID, correlationId);
        startedAtNanos = System.nanoTime();
        Listener<ResponseT> loggingListener = new ForwardingClientCallListener.SimpleForwardingClientCallListener<>(listener) {
          @Override
          public void onClose(io.grpc.Status status, Metadata trailers) {
            log.info("gRPC client call peer=roadmap-service method={} correlationId={} durationMs={} status={}",
                method.getFullMethodName(), correlationId,
                (System.nanoTime() - startedAtNanos) / 1_000_000, status.getCode());
            super.onClose(status, trailers);
          }
        };
        super.start(loggingListener, headers);
      }
    };
  }
}
