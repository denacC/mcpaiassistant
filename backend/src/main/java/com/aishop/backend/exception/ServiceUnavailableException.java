package com.aishop.backend.exception;

import org.springframework.http.HttpStatus;

public class ServiceUnavailableException extends ApiException {

  public ServiceUnavailableException(String detail) {
    super(HttpStatus.SERVICE_UNAVAILABLE, "Service unavailable", detail);
  }
}
