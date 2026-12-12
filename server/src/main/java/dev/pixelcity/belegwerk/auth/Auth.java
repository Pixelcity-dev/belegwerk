// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.auth;

import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.engine.Hashes;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Sessions and the role/permission matrix (mirrored in docs/PERMISSIONS.md, checked by PermissionsDocTest). */
public final class Auth {
  private Auth() {}

  public static final Duration SESSION_TTL = Duration.ofHours(12);
  public static final int MAX_FAILED_LOGINS = 10;
  public static final Duration LOCKOUT = Duration.ofMinutes(15);

  public static final List<String> ROLES = List.of("owner", "admin", "member", "viewer", "auditor");

  public static final Map<String, Set<String>> PERMISSIONS = Map.of(
      "read", Set.of("owner", "admin", "member", "viewer", "auditor"),
      "validate", Set.of("owner", "admin", "member", "viewer", "auditor"),
      "invoices.write", Set.of("owner", "admin", "member"),
      "inbox.write", Set.of("owner", "admin", "member"),
      "inbox.decide", Set.of("owner", "admin", "member"),
      "settings.manage", Set.of("owner", "admin"),
      "members.manage", Set.of("owner", "admin"),
      "archive.export", Set.of("owner", "admin", "auditor"),
      "audit.read", Set.of("owner", "admin", "auditor"));

  public static boolean can(String role, String permission) {
    var roles = PERMISSIONS.get(permission);
    if (roles == null) throw new IllegalArgumentException("unknown permission " + permission);
    return roles.contains(role);
  }

  public record User(UUID id, String email, String name, String language, boolean operator) {
    public String label() { return name + " <" + email + ">"; }
  }

  /** Creates a session and returns the cookie token. Only the token's hash is stored. */
  public static String createSession(Connection c, UUID userId, String ip, String userAgent) throws SQLException {
    String token = Crypto.token();
    Db.update(c, "insert into sessions (id, user_id, ip, user_agent, expires_at) values (?,?,?,?,?)",
        Hashes.sha256(token), userId, ip, userAgent == null ? null : userAgent.substring(0, Math.min(200, userAgent.length())),
        Instant.now().plus(SESSION_TTL));
    return token;
  }

  public static User userForToken(Db db, String token) {
    if (token == null || token.isBlank()) return null;
    var row = db.one("select u.id, u.email, u.name, u.language, u.is_operator from sessions s join users u on u.id = s.user_id "
        + "where s.id = ? and s.expires_at > now()", Hashes.sha256(token));
    if (row == null) return null;
    return new User((UUID) row.get("id"), (String) row.get("email"), (String) row.get("name"), (String) row.get("language"),
        (Boolean) row.get("isOperator"));
  }

  public static String sessionId(String token) { return Hashes.sha256(token); }
}
