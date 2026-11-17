package com.memap.storage.exception;

public class AppException extends RuntimeException {
  private ErrorCode errorCode;
  private String detail;

  public AppException(ErrorCode errorCode) {
    super(errorCode.getMessage());
    this.errorCode = errorCode;
  }

  /** Adds a short machine-readable reason (for example TYPE or TOO_LARGE) that is returned with the message. */
  public AppException(ErrorCode errorCode, String detail) {
    super(errorCode.getMessage() + ": " + detail);
    this.errorCode = errorCode;
    this.detail = detail;
  }

  public String getDetail() {
    return detail;
  }

  public ErrorCode getErrorCode() {
    return errorCode;
  }

  public void setErrorCode(ErrorCode errorCode) {
    this.errorCode = errorCode;
  }
}
