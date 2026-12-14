package com.aishop.backend.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aishop.backend.config.SecurityConfig;
import com.aishop.backend.controller.OrderController;
import com.aishop.backend.service.OrderService;
import com.aishop.backend.web.RequestIdFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(OrderController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class ProblemDetailApiTests {

  @Autowired MockMvc mvc;
  @MockitoBean OrderService orders;
  @MockitoBean JwtDecoder decoder;

  @Test
  void applicationExceptionBecomesProblemDetail() throws Exception {
    when(orders.getMyOrder(7L, 4L)).thenThrow(new NotFoundException("Order not found."));

    mvc.perform(
            get("/api/orders/my/4")
                .with(jwt().jwt(j -> j.subject("7")))
                .header(RequestIdFilter.HEADER, "trace-123"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(header().string(RequestIdFilter.HEADER, "trace-123"))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("Resource not found"))
        .andExpect(jsonPath("$.detail").value("Order not found."))
        .andExpect(jsonPath("$.instance").value("/api/orders/my/4"))
        .andExpect(jsonPath("$.requestId").value("trace-123"))
        .andExpect(jsonPath("$.timestamp").exists());
  }

  @Test
  void beanValidationErrorsListInvalidFields() throws Exception {
    mvc.perform(
            post("/api/orders")
                .with(jwt().jwt(j -> j.subject("7")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.title").value("Validation failed"))
        .andExpect(jsonPath("$.errors.firstName").exists())
        .andExpect(jsonPath("$.errors.postalCode").exists());
  }

  @Test
  void malformedJsonIsBadRequestProblem() throws Exception {
    mvc.perform(
            post("/api/orders")
                .with(jwt().jwt(j -> j.subject("7")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not json"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400));
  }

  @Test
  void unexpectedErrorsDoNotLeakInternals() throws Exception {
    when(orders.getMyOrder(anyLong(), any()))
        .thenThrow(new IllegalStateException("SELECT * FROM secret_table"));

    mvc.perform(get("/api/orders/my/4").with(jwt().jwt(j -> j.subject("7"))))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.title").value("Internal server error"))
        .andExpect(jsonPath("$.detail", not(containsString("secret_table"))));
  }

  @Test
  void nonNumericTokenSubjectIsUnauthorizedProblem() throws Exception {
    mvc.perform(get("/api/orders/my").with(jwt().jwt(j -> j.subject("not-a-number"))))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.detail").value("Invalid token subject."));
  }
}
