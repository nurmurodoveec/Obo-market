package uz.obo.platform.common.web;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.List;

public final class Cookies {

  private Cookies() {}

  /**
   * Every value the request carries for a cookie name. A browser sends a cookie once; more than one
   * value means someone is trying to shadow it, and callers treat that as no cookie at all.
   */
  public static List<String> values(HttpServletRequest request, String name) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return List.of();
    }
    return Arrays.stream(cookies)
        .filter(cookie -> cookie.getName().equals(name))
        .map(Cookie::getValue)
        .toList();
  }
}
