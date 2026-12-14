package com.aishop.backend.exception;

import org.springframework.http.HttpStatus;

public class BadRequestException extends ApiException {

  public BadRequestException(String detail) {
    super(HttpStatus.BAD_REQUEST, "Bad request", detail);
  }
}
