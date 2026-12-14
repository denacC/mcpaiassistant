package com.aishop.backend.exception;

import org.springframework.http.HttpStatus;

public class PaymentProviderException extends ApiException {

  public PaymentProviderException(String detail) {
    super(HttpStatus.BAD_GATEWAY, "Payment provider unavailable", detail);
  }
}
