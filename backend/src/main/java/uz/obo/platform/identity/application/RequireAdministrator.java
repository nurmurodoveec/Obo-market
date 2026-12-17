package uz.obo.platform.identity.application;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Put on a controller method that only the signed-in administrator may call; the method can take an
 * {@link AuthenticatedSession} parameter. It is {@link RequireSession} for the administrator's
 * role, for modules that must not know the identity module's roles.
 *
 * <p>This is the check at the door. An operation that changes anything checks again inside its own
 * transaction, with {@link StaffAccessService#requireAdministrator}.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireAdministrator {}
