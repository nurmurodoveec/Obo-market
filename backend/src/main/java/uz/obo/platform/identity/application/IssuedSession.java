package uz.obo.platform.identity.application;

import uz.obo.platform.identity.domain.Session;

/**
 * A session that has just been created.
 *
 * @param token the secret for the browser's cookie; it exists only here and is never stored
 */
public record IssuedSession(String token, Session session) {}
