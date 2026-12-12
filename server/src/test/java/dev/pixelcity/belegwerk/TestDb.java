// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk;

import dev.pixelcity.belegwerk.db.Db;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

/** One throwaway PostgreSQL 16 for the whole test run. */
public final class TestDb {
  private static PostgreSQLContainer<?> pg;
  private static Db db;

  public static synchronized Db db() {
    if (db == null) {
      pg = new PostgreSQLContainer<>("postgres:16-alpine");
      pg.start();
      db = new Db(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
    }
    return db;
  }

  public static UUID newOrg() {
    UUID id = Db.uuid7();
    db().update("insert into organizations (id, name) values (?, ?)", id, "Test Org " + id);
    return id;
  }
}
