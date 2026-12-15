package uz.obo.platform.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

class ApiExceptionHandlerTest {

  private final ApiExceptionHandler handler = new ApiExceptionHandler();
  private final ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest());

  @Test
  void ourOwnFailureWhileSpringReadsTheBodyKeepsItsCode() {
    HttpMessageNotReadableException unreadable =
        new HttpMessageNotReadableException(
            "JSON parse error",
            new IllegalStateException(new ApplicationException(ErrorCode.REQUEST_TOO_LARGE)),
            new MockHttpInputMessage(new byte[0]));

    ResponseEntity<Object> response =
        handler.handleExceptionInternal(
            unreadable, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(response.getBody())
        .isInstanceOfSatisfying(
            ErrorResponse.class,
            body -> assertThat(body.error().code()).isEqualTo("REQUEST_TOO_LARGE"));
  }

  @Test
  void anOrdinaryUnreadableBodyIsAnInvalidRequest() {
    HttpMessageNotReadableException unreadable =
        new HttpMessageNotReadableException(
            "JSON parse error",
            new IllegalStateException("unexpected character"),
            new MockHttpInputMessage(new byte[0]));

    ResponseEntity<Object> response =
        handler.handleExceptionInternal(
            unreadable, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody())
        .isInstanceOfSatisfying(
            ErrorResponse.class,
            body -> assertThat(body.error().code()).isEqualTo("INVALID_REQUEST"));
  }
}
