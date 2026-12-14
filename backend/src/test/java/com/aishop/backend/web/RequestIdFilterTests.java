package com.aishop.backend.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTests {

  private final RequestIdFilter filter = new RequestIdFilter();

  @Test
  void propagatesValidIncomingIdToMdcAndResponse() throws Exception {
    var request = new MockHttpServletRequest("GET", "/api/products");
    request.addHeader(RequestIdFilter.HEADER, "abc-123");
    var response = new MockHttpServletResponse();
    var seenInMdc = new AtomicReference<String>();

    filter.doFilter(
        request,
        response,
        new MockFilterChain() {
          @Override
          public void doFilter(
              jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
            seenInMdc.set(MDC.get(RequestIdFilter.MDC_KEY));
          }
        });

    assertEquals("abc-123", seenInMdc.get());
    assertEquals("abc-123", response.getHeader(RequestIdFilter.HEADER));
    assertNull(MDC.get(RequestIdFilter.MDC_KEY), "MDC must be cleared after the request");
  }

  @Test
  void generatesIdWhenMissing() throws Exception {
    var response = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest(), response, new MockFilterChain());

    String generated = response.getHeader(RequestIdFilter.HEADER);
    assertEquals(generated, UUID.fromString(generated).toString());
  }

  @Test
  void replacesUnsafeIdsToPreventLogInjection() {
    for (String unsafe : new String[] {"", "  ", "a\nFAKE LOG LINE", "x".repeat(65), "<script>"}) {
      String resolved = RequestIdFilter.resolve(unsafe);
      assertTrue(resolved.matches("[0-9a-f-]{36}"), () -> "not replaced: " + unsafe);
    }
    assertEquals("ok_id.1", RequestIdFilter.resolve(" ok_id.1 "));
  }
}
