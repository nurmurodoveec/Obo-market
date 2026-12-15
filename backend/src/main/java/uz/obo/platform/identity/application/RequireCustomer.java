package uz.obo.platform.identity.application;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Put on a controller method that only a signed-in customer may call: {@link RequireSession} for
 * the customer role alone. Staff get {@code 403 FORBIDDEN}.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireCustomer {}
