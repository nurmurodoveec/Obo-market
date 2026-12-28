package uz.obo.platform.identity.application;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Put on a controller method that anyone may call and that answers a signed-in user differently.
 * The method takes an {@code Optional<AuthenticatedSession>} parameter.
 *
 * <p>A request with no session cookie is a guest's. A request that carries the cookie must carry a
 * live session, exactly as under {@link RequireSession}: a stale, unknown or repeated cookie is
 * refused as {@code UNAUTHENTICATED} and is never quietly treated as a guest, and a user who must
 * first change a temporary password is refused as {@code PASSWORD_CHANGE_REQUIRED}. That is how the
 * running system treats these requests.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface SessionIfPresent {}
