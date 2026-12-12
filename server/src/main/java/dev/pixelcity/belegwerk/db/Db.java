// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.db;

import com.fasterxml.jackson.databind.JsonNode;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.pixelcity.belegwerk.Json;
import org.flywaydb.core.Flyway;
import org.postgresql.util.PGobject;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Thin JDBC layer: a pool, transactions, and rows as camelCase maps ready for JSON. */
public final class Db implements AutoCloseable {
  private final HikariDataSource ds;

  public Db(String url, String user, String password) {
    var cfg = new HikariConfig();
    cfg.setJdbcUrl(url);
    cfg.setUsername(user);
    cfg.setPassword(password);
    cfg.setMaximumPoolSize(10);
    this.ds = new HikariDataSource(cfg);
    Flyway.configure().dataSource(ds).load().migrate();
  }

  @FunctionalInterface
  public interface Tx<T> { T run(Connection c) throws Exception; }

  public <T> T tx(Tx<T> work) {
    try (Connection c = ds.getConnection()) {
      c.setAutoCommit(false);
      try {
        T r = work.run(c);
        c.commit();
        return r;
      } catch (Exception e) {
        c.rollback();
        throw e instanceof RuntimeException re ? re : new RuntimeException(e);
      }
    } catch (SQLException e) {
      throw new RuntimeException(e);
    }
  }

  public List<Map<String, Object>> query(String sql, Object... params) { return tx(c -> query(c, sql, params)); }

  public Map<String, Object> one(String sql, Object... params) { return tx(c -> one(c, sql, params)); }

  public int update(String sql, Object... params) { return tx(c -> update(c, sql, params)); }

  public static List<Map<String, Object>> query(Connection c, String sql, Object... params) throws SQLException {
    try (PreparedStatement ps = prepare(c, sql, params); ResultSet rs = ps.executeQuery()) {
      var md = rs.getMetaData();
      var out = new ArrayList<Map<String, Object>>();
      while (rs.next()) {
        var row = new LinkedHashMap<String, Object>();
        for (int i = 1; i <= md.getColumnCount(); i++) row.put(camel(md.getColumnLabel(i)), value(rs, i, md.getColumnType(i), md.getColumnTypeName(i)));
        out.add(row);
      }
      return out;
    }
  }

  public static Map<String, Object> one(Connection c, String sql, Object... params) throws SQLException {
    var rows = query(c, sql, params);
    return rows.isEmpty() ? null : rows.getFirst();
  }

  public static int update(Connection c, String sql, Object... params) throws SQLException {
    try (PreparedStatement ps = prepare(c, sql, params)) {
      return ps.executeUpdate();
    }
  }

  /** Wraps a value for a jsonb parameter. */
  public static PGobject jsonb(Object value) {
    try {
      var o = new PGobject();
      o.setType("jsonb");
      o.setValue(value instanceof String s ? s : Json.MAPPER.writeValueAsString(value));
      return o;
    } catch (Exception e) {
      throw new IllegalArgumentException(e);
    }
  }

  private static PreparedStatement prepare(Connection c, String sql, Object... params) throws SQLException {
    PreparedStatement ps = c.prepareStatement(sql);
    for (int i = 0; i < params.length; i++) {
      Object p = params[i];
      if (p == null) ps.setNull(i + 1, Types.NULL);
      else if (p instanceof Instant t) ps.setObject(i + 1, OffsetDateTime.ofInstant(t, ZoneOffset.UTC));
      else ps.setObject(i + 1, p);
    }
    return ps;
  }

  private static Object value(ResultSet rs, int i, int type, String typeName) throws SQLException {
    if (rs.getObject(i) == null) return null;
    return switch (typeName) {
      case "timestamptz" -> rs.getObject(i, OffsetDateTime.class).toInstant();
      case "date" -> rs.getObject(i, LocalDate.class);
      case "jsonb", "json" -> parse(rs.getString(i));
      case "bytea" -> rs.getBytes(i);
      default -> rs.getObject(i);
    };
  }

  private static JsonNode parse(String s) {
    try { return Json.MAPPER.readTree(s); } catch (Exception e) { throw new IllegalStateException(e); }
  }

  static String camel(String snake) {
    var sb = new StringBuilder();
    boolean up = false;
    for (char ch : snake.toCharArray()) {
      if (ch == '_') up = true;
      else { sb.append(up ? Character.toUpperCase(ch) : ch); up = false; }
    }
    return sb.toString();
  }

  private static final SecureRandom RNG = new SecureRandom();

  /** RFC 9562 UUIDv7: 48-bit unix millis, version 7, variant 2, random rest. */
  public static UUID uuid7() {
    long ms = System.currentTimeMillis();
    long hi = (ms << 16) | 0x7000L | (RNG.nextInt() & 0x0FFFL);
    long lo = (RNG.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
    return new UUID(hi, lo);
  }

  @Override
  public void close() { ds.close(); }
}
