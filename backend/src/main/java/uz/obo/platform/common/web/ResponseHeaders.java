package uz.obo.platform.common.web;

import jakarta.servlet.http.HttpServletResponse;

/** Headers every API response carries. The API returns data only, never a page to render. */
final class ResponseHeaders {

  private ResponseHeaders() {}

  static void apply(HttpServletResponse response) {
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("Referrer-Policy", "no-referrer");
    response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
    response.setHeader("Cache-Control", "no-store");
  }
}
