package uz.obo.platform.identity.domain;

/** The passwords attackers try first. */
public interface CommonPasswords {

  /** Whether {@code password}, ignoring case, is one of them. */
  boolean contains(String password);
}
