package com.aishop.backend.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class PaginationHeadersTests {

  @BeforeEach
  void bindRequest() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/products");
    request.setQueryString("q=phone&page=1&size=2");
    request.addParameter("q", "phone");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
  }

  @AfterEach
  void unbindRequest() {
    RequestContextHolder.resetRequestAttributes();
  }

  private static PageImpl<String> page(int number, int size, long total) {
    return new PageImpl<>(List.of("a", "b"), PageRequest.of(number, size), total);
  }

  @Test
  void writesCountsAndPagePosition() {
    HttpHeaders headers = PaginationHeaders.headersFor(page(1, 2, 7));

    assertEquals("7", headers.getFirst(PaginationHeaders.TOTAL_COUNT));
    assertEquals("4", headers.getFirst(PaginationHeaders.TOTAL_PAGES));
    assertEquals("1", headers.getFirst(PaginationHeaders.PAGE));
    assertEquals("2", headers.getFirst(PaginationHeaders.PAGE_SIZE));
  }

  @Test
  void middlePageHasAllFourRelations() {
    String link = PaginationHeaders.headersFor(page(1, 2, 7)).getFirst(HttpHeaders.LINK);

    assertTrue(link.contains("page=0&size=2>; rel=\"first\""), link);
    assertTrue(link.contains("page=0&size=2>; rel=\"prev\""), link);
    assertTrue(link.contains("page=2&size=2>; rel=\"next\""), link);
    assertTrue(link.contains("page=3&size=2>; rel=\"last\""), link);
    assertTrue(link.contains("q=phone"), "existing filters must be preserved: " + link);
  }

  @Test
  void firstPageHasNoPrevRelation() {
    String link = PaginationHeaders.headersFor(page(0, 2, 7)).getFirst(HttpHeaders.LINK);

    assertFalse(link.contains("rel=\"prev\""), link);
    assertTrue(link.contains("rel=\"next\""), link);
  }

  @Test
  void lastPageHasNoNextRelation() {
    String link = PaginationHeaders.headersFor(page(3, 2, 7)).getFirst(HttpHeaders.LINK);

    assertTrue(link.contains("rel=\"prev\""), link);
    assertFalse(link.contains("rel=\"next\""), link);
  }

  @Test
  void emptyResultStillLinksFirstAndLast() {
    PageImpl<String> empty = new PageImpl<>(List.of(), PageRequest.of(0, 2), 0);
    HttpHeaders headers = PaginationHeaders.headersFor(empty);

    assertEquals("0", headers.getFirst(PaginationHeaders.TOTAL_COUNT));
    assertEquals("0", headers.getFirst(PaginationHeaders.TOTAL_PAGES));
    String link = headers.getFirst(HttpHeaders.LINK);
    assertTrue(link.contains("rel=\"first\"") && link.contains("rel=\"last\""), link);
  }

  @Test
  void unpagedResultOmitsPositionAndLinks() {
    HttpHeaders headers =
        PaginationHeaders.headersFor(new PageImpl<>(List.of("a"), Pageable.unpaged(), 1));

    assertEquals("1", headers.getFirst(PaginationHeaders.TOTAL_COUNT));
    assertNull(headers.getFirst(PaginationHeaders.PAGE));
    assertNull(headers.getFirst(HttpHeaders.LINK));
  }

  @Test
  void okReturnsContentAsBodyAndHeaders() {
    ResponseEntity<List<String>> response = PaginationHeaders.ok(page(0, 2, 2));

    assertEquals(List.of("a", "b"), response.getBody());
    assertEquals("2", response.getHeaders().getFirst(PaginationHeaders.TOTAL_COUNT));
  }
}
