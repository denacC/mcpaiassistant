package com.aishop.backend.web;

import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

public final class PaginationHeaders {

  public static final String TOTAL_COUNT = "X-Total-Count";
  public static final String TOTAL_PAGES = "X-Total-Pages";
  public static final String PAGE = "X-Page";
  public static final String PAGE_SIZE = "X-Page-Size";

  private PaginationHeaders() {}

  public static <T> ResponseEntity<List<T>> ok(Page<T> page) {
    return ResponseEntity.ok().headers(headersFor(page)).body(page.getContent());
  }

  static HttpHeaders headersFor(Page<?> page) {
    HttpHeaders headers = new HttpHeaders();
    headers.add(TOTAL_COUNT, Long.toString(page.getTotalElements()));
    headers.add(TOTAL_PAGES, Integer.toString(page.getTotalPages()));
    if (page.getPageable().isPaged()) {
      headers.add(PAGE, Integer.toString(page.getNumber()));
      headers.add(PAGE_SIZE, Integer.toString(page.getSize()));
      String links = links(page);
      if (!links.isEmpty()) {
        headers.add(HttpHeaders.LINK, links);
      }
    }
    return headers;
  }

  private static String links(Page<?> page) {
    List<String> links = new ArrayList<>();
    int lastPage = Math.max(page.getTotalPages() - 1, 0);
    links.add(link(0, page.getSize(), "first"));
    if (page.hasPrevious()) {
      links.add(link(page.getNumber() - 1, page.getSize(), "prev"));
    }
    if (page.hasNext()) {
      links.add(link(page.getNumber() + 1, page.getSize(), "next"));
    }
    links.add(link(lastPage, page.getSize(), "last"));
    return String.join(", ", links);
  }

  private static String link(int page, int size, String relation) {
    String uri =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .replaceQueryParam("page", page)
            .replaceQueryParam("size", size)
            .build()
            .toUriString();
    return "<" + uri + ">; rel=\"" + relation + "\"";
  }
}
