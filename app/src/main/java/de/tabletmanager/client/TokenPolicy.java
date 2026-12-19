package de.tabletmanager.client;

/** Matches the adapter's existing URL-safe token validation. */
final class TokenPolicy {
    static boolean valid(String token) {
        return token!=null&&token.matches("[A-Za-z0-9_-]{32,128}");
    }
}
