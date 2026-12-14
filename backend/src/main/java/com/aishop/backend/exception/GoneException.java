package com.aishop.backend.exception;

import org.springframework.http.HttpStatus;

public class GoneException extends ApiException {

  public GoneException(String detail) {
    super(HttpStatus.GONE, "Gone", detail);
  }
}
