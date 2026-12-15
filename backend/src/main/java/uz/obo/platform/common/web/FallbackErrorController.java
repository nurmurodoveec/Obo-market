package uz.obo.platform.common.web;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.error.ErrorCode;

/**
 * Errors the servlet container reports before a controller runs (a malformed URL, for example).
 * They get the same response shape as everything else instead of the container's default page.
 */
@RestController
class FallbackErrorController implements ErrorController {

  @RequestMapping("${server.error.path:/error}")
  ResponseEntity<ErrorResponse> error(HttpServletRequest request, HttpServletResponse response) {
    ResponseHeaders.apply(response);
    ErrorCode code =
        request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) instanceof Integer status
            ? switch (status) {
              case 404 -> ErrorCode.NOT_FOUND;
              case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
              default -> status < 500 ? ErrorCode.INVALID_REQUEST : ErrorCode.INTERNAL_ERROR;
            }
            : ErrorCode.INTERNAL_ERROR;
    return ResponseEntity.status(ApiExceptionHandler.statusOf(code))
        .body(ErrorResponse.of(code, code.message(), RequestIdFilter.requestId(request)));
  }
}
