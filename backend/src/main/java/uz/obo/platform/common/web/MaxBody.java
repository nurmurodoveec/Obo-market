package uz.obo.platform.common.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The largest request body, in bytes, a handler method accepts. Without it the limit is {@link
 * BodyLimit#DEFAULT_BYTES}. A larger body is refused with {@code REQUEST_TOO_LARGE} before any of
 * it is interpreted.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface MaxBody {
  long value();
}
