package uz.obo.platform.identity.application;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import uz.obo.platform.identity.domain.Role;

/**
 * Put on a controller method that only a signed-in user may call. The method can take an {@link
 * AuthenticatedSession} parameter. A request that changes something must also carry the session's
 * CSRF token in the {@code X-CSRF-Token} header.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireSession {

  /** Roles that may call the method; empty means any signed-in user. */
  Role[] roles() default {};

  /** Whether a user who must first change a temporary password may call the method. */
  boolean allowPasswordChange() default false;
}
