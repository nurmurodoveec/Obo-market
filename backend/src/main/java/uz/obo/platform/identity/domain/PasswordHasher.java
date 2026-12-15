package uz.obo.platform.identity.domain;

public interface PasswordHasher {

  String hash(String password);

  /**
   * Whether {@code password} is the one behind {@code encodedHash}. Takes the same time for a wrong
   * password and for a hash it does not accept.
   */
  boolean verify(String encodedHash, String password);

  /**
   * Does the work of a verification without a real hash, so that signing in to an account that does
   * not exist takes as long as a wrong password.
   */
  void verifyNothing(String password);
}
