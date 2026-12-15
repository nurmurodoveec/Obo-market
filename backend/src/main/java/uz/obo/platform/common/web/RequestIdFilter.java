package uz.obo.platform.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request an id and every response the standard headers. The id is generated here,
 * never read from the client; it appears in error responses and in every log line of the request.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

  static final String ATTRIBUTE = RequestIdFilter.class.getName() + ".requestId";
  private static final String LOG_KEY = "requestId";

  /** The id of {@code request}; a new one when the request failed before reaching this filter. */
  static String requestId(HttpServletRequest request) {
    return request.getAttribute(ATTRIBUTE) instanceof String id ? id : UUID.randomUUID().toString();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String requestId = UUID.randomUUID().toString();
    request.setAttribute(ATTRIBUTE, requestId);
    ResponseHeaders.apply(response);
    MDC.put(LOG_KEY, requestId);
    try {
      chain.doFilter(request, response);
    } finally {
      MDC.remove(LOG_KEY);
    }
  }
}
