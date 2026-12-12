// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.audit;

import dev.pixelcity.belegwerk.Json;
import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.engine.Hashes;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Instance-wide, append-only, hash-chained audit log. Never put invoice contents or secrets in {@code detail}. */
public final class Audit {
  private Audit() {}

  public static void log(Connection c, UUID org, UUID actorId, String actor, String action, String target,
                         Map<String, ?> detail, String ip) throws SQLException {
    Db.query(c, "select pg_advisory_xact_lock(hashtextextended('audit', 0))");
    var last = Db.one(c, "select entry_hash from audit_log order by seq desc limit 1");
    String prev = last == null ? Archive.GENESIS : (String) last.get("entryHash");
    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    String det = canonical(detail == null ? Map.of() : detail);
    Db.update(c, "insert into audit_log (org_id, actor_id, actor, action, target, detail, ip, created_at, prev_hash, entry_hash) values (?,?,?,?,?,?,?,?,?,?)",
        org, actorId, actor, action, target, Db.jsonb(det), ip, now, prev, hash(prev, org, actor, action, target, det, ip, now));
  }

  /** Returns the problems found; empty means the chain is intact. */
  public static List<String> verify(Connection c) throws SQLException {
    var problems = new ArrayList<String>();
    String prev = Archive.GENESIS;
    for (var e : Db.query(c, "select * from audit_log order by seq")) {
      String det = canonical(Json.MAPPER.convertValue(e.get("detail"), Map.class));
      String expect = hash((String) e.get("prevHash"), (UUID) e.get("orgId"), (String) e.get("actor"), (String) e.get("action"),
          (String) e.get("target"), det, (String) e.get("ip"), (Instant) e.get("createdAt"));
      if (!prev.equals(e.get("prevHash"))) problems.add("audit " + e.get("seq") + ": chain broken");
      if (!expect.equals(e.get("entryHash"))) problems.add("audit " + e.get("seq") + ": entry hash mismatch");
      prev = (String) e.get("entryHash");
    }
    return problems;
  }

  private static String hash(String prev, UUID org, String actor, String action, String target, String detail, String ip, Instant at) {
    return Hashes.sha256(String.join("\n", prev, String.valueOf(org), actor, action, String.valueOf(target), detail, String.valueOf(ip), at.toString()));
  }

  private static final com.fasterxml.jackson.databind.ObjectMapper CANON = Json.MAPPER.copy()
      .configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

  /** jsonb reorders keys, so hash a key-sorted rendering. */
  private static String canonical(Map<?, ?> m) {
    try {
      return CANON.writeValueAsString(m);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
