package com.memap.storage.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GlobalExceptionHandlerStorageTest {
  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  @Test void missingObjectMapsToNotFoundResponse() {
    var response = handler.handlingAppException(new AppException(ErrorCode.FILE_NOT_FOUND));

    assertThat(response.getStatusCode().value()).isEqualTo(404);
    assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.FILE_NOT_FOUND.getCode());
  }

  @Test void unavailableBackendMapsToServiceUnavailableWithoutInternalDetails() {
    var response = handler.handlingAppException(new AppException(ErrorCode.STORAGE_BACKEND_UNAVAILABLE));

    assertThat(response.getStatusCode().value()).isEqualTo(503);
    assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.STORAGE_BACKEND_UNAVAILABLE.getCode());
    assertThat(response.getBody().getMessage()).doesNotContain("secret", "credential", "stack");
  }

  @Test void invalidStorageKeyMapsToBadRequest() {
    var response = handler.handlingAppException(new AppException(ErrorCode.INVALID_STORAGE_KEY));

    assertThat(response.getStatusCode().value()).isEqualTo(400);
    assertThat(response.getBody().getCode()).isEqualTo(ErrorCode.INVALID_STORAGE_KEY.getCode());
  }
}
