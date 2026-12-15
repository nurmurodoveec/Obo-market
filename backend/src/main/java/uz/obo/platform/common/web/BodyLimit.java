package uz.obo.platform.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * Caps the size of every request body: {@value #DEFAULT_BYTES} bytes unless the handler method says
 * otherwise with {@link MaxBody}. A declared {@code Content-Length} over the limit is refused at
 * once; a body that does not declare its length is cut off as soon as it passes the limit.
 */
@Configuration
class BodyLimit implements WebMvcConfigurer {

  static final long DEFAULT_BYTES = 16 * 1024;
  private static final String ATTRIBUTE = BodyLimit.class.getName() + ".request";

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(new Interceptor()).order(Ordered.HIGHEST_PRECEDENCE);
  }

  /** Runs once the handler is known and before the body is read. */
  static final class Interceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(
        HttpServletRequest request, HttpServletResponse response, Object handler) {
      MaxBody declared =
          handler instanceof HandlerMethod method
              ? method.getMethodAnnotation(MaxBody.class)
              : null;
      long limit = declared == null ? DEFAULT_BYTES : declared.value();
      if (request.getContentLengthLong() > limit) {
        throw new ApplicationException(ErrorCode.REQUEST_TOO_LARGE);
      }
      if (request.getAttribute(ATTRIBUTE) instanceof LimitedRequest limited) {
        limited.limit = limit;
      }
      return true;
    }
  }

  /** Puts every request behind a counting stream, so the limit also holds without a length. */
  @Component
  @Order(Ordered.HIGHEST_PRECEDENCE + 1)
  static class Filter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
        HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
      LimitedRequest limited = new LimitedRequest(request);
      request.setAttribute(ATTRIBUTE, limited);
      chain.doFilter(limited, response);
    }
  }

  private static final class LimitedRequest extends HttpServletRequestWrapper {

    private long limit = DEFAULT_BYTES;
    private ServletInputStream stream;

    LimitedRequest(HttpServletRequest request) {
      super(request);
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
      if (stream == null) {
        stream = new Counting(super.getInputStream());
      }
      return stream;
    }

    @Override
    public BufferedReader getReader() throws IOException {
      String encoding = getCharacterEncoding();
      Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
      return new BufferedReader(new InputStreamReader(getInputStream(), charset));
    }

    private final class Counting extends ServletInputStream {

      private final ServletInputStream source;
      private long read;

      Counting(ServletInputStream source) {
        this.source = source;
      }

      @Override
      public int read() throws IOException {
        int value = source.read();
        if (value >= 0) {
          count(1);
        }
        return value;
      }

      @Override
      public int read(byte[] buffer, int offset, int length) throws IOException {
        int count = source.read(buffer, offset, length);
        if (count > 0) {
          count(count);
        }
        return count;
      }

      private void count(int bytes) {
        read += bytes;
        if (read > limit) {
          throw new ApplicationException(ErrorCode.REQUEST_TOO_LARGE);
        }
      }

      @Override
      public boolean isFinished() {
        return source.isFinished();
      }

      @Override
      public boolean isReady() {
        return source.isReady();
      }

      @Override
      public void setReadListener(ReadListener listener) {
        source.setReadListener(listener);
      }
    }
  }
}
