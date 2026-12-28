package uz.obo.platform.identity.application;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Put on a controller method that the signed-in administrator or an employee may call; the method
 * can take an {@link AuthenticatedSession} parameter. It is {@link RequireSession} for the two
 * staff roles, for modules that must not know the identity module's roles.
 *
 * <p>This is the check at the door. What this member of staff may do is decided inside the
 * operation's own transaction, with {@link StaffAccessService}.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireStaff {}
