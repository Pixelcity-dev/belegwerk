// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.archive;

import dev.pixelcity.belegwerk.TestDb;
import dev.pixelcity.belegwerk.audit.Audit;
import dev.pixelcity.belegwerk.db.Db;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ArchiveTest {
  @TempDir Path dir;

  @Test
  void storeIsIdempotentAndVerifies() {
    var archive = new Archive(dir);
    var org = TestDb.newOrg();
    var db = TestDb.db();
    var a = db.tx(c -> archive.store(c, org, "<a/>".getBytes(), "a.xml", "application/xml", "test"));
    var b = db.tx(c -> archive.store(c, org, "<b/>".getBytes(), "b.xml", "application/xml", "test"));
    var a2 = db.tx(c -> archive.store(c, org, "<a/>".getBytes(), "again.xml", "application/xml", "test"));
    assertEquals(a, a2);
    assertNotEquals(a, b);
    var v = db.tx(c -> archive.verify(c, org));
    assertTrue(v.ok(), v.problems().toString());
    assertEquals(2, v.checked());
  }

  @Test
  void modifiedFileIsDetected() throws Exception {
    var archive = new Archive(dir);
    var org = TestDb.newOrg();
    var db = TestDb.db();
    db.tx(c -> archive.store(c, org, "<invoice>100.00</invoice>".getBytes(), "x.xml", "application/xml", "test"));
    String sha = (String) db.one("select sha256 from documents where org_id = ?", org).get("sha256");
    Path file = archive.path(sha);
    assertFalse(Files.isWritable(file), "archive files must be read-only");
    Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
    Files.writeString(file, "<invoice>999.00</invoice>");
    var v = db.tx(c -> archive.verify(c, org));
    assertFalse(v.ok());
    assertTrue(v.problems().getFirst().contains("does not match"), v.problems().toString());
    assertThrows(Archive.TamperedException.class, () -> archive.read(sha));
  }

  @Test
  void ledgerAndDocumentsCannotBeChangedBySql() {
    var archive = new Archive(dir);
    var org = TestDb.newOrg();
    var db = TestDb.db();
    db.tx(c -> archive.store(c, org, "<c/>".getBytes(), "c.xml", "application/xml", "test"));
    assertThrows(RuntimeException.class, () -> db.update("update archive_ledger set actor = 'evil' where org_id = ?", org));
    assertThrows(RuntimeException.class, () -> db.update("delete from documents where org_id = ?", org));
  }

  @Test
  void auditChainVerifies() {
    var db = TestDb.db();
    var org = TestDb.newOrg();
    db.tx(c -> { Audit.log(c, org, null, "system", "test.one", "x", Map.of("b", "2", "a", "1"), "127.0.0.1"); return null; });
    db.tx(c -> { Audit.log(c, org, null, "system", "test.two", null, null, null); return null; });
    assertEquals(java.util.List.of(), db.tx(Audit::verify));
    assertThrows(RuntimeException.class, () -> db.update("delete from audit_log"));
  }

  @Test
  void uuid7IsTimeOrdered() throws Exception {
    var a = Db.uuid7();
    Thread.sleep(2);
    var b = Db.uuid7();
    assertEquals(7, a.version());
    assertTrue(a.compareTo(b) < 0 || Long.compareUnsigned(a.getMostSignificantBits(), b.getMostSignificantBits()) < 0);
  }
}
