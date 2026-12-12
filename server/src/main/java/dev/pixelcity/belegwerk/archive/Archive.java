// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.archive;

import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.engine.Hashes;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Write-once, content-addressed file store plus a hash-chained ledger per organisation.
 * Files live at {@code root/ab/cd/<sha256>}, are made read-only, and are re-hashed on every read.
 */
public final class Archive {
  public static final String GENESIS = "0".repeat(64);
  private final Path root;

  public Archive(Path root) {
    this.root = root;
    try {
      Files.createDirectories(root.resolve("tmp"));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static final class TamperedException extends RuntimeException {
    TamperedException(String m) { super(m); }
  }

  public record Verification(boolean ok, int checked, List<String> problems, String head) {}

  Path path(String sha) { return root.resolve(sha.substring(0, 2)).resolve(sha.substring(2, 4)).resolve(sha); }

  /** Stores bytes once and returns their SHA-256. Existing files are never overwritten. */
  public String put(byte[] data) {
    String sha = Hashes.sha256(data);
    Path target = path(sha);
    if (Files.exists(target)) return sha;
    try {
      Files.createDirectories(target.getParent());
      Path tmp = Files.createTempFile(root.resolve("tmp"), "in", ".part");
      Files.write(tmp, data);
      try {
        Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
      } catch (FileAlreadyExistsException e) {
        Files.deleteIfExists(tmp);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(tmp, target);
      }
      try {
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("r--r-----"));
      } catch (UnsupportedOperationException ignored) {
        target.toFile().setReadOnly();
      }
      return sha;
    } catch (FileAlreadyExistsException e) {
      return sha;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Reads a file and checks its hash. */
  public byte[] read(String sha) {
    try {
      byte[] data = Files.readAllBytes(path(sha));
      if (!Hashes.sha256(data).equals(sha)) throw new TamperedException("Archive file " + sha + " does not match its checksum");
      return data;
    } catch (IOException e) {
      throw new TamperedException("Archive file " + sha + " is missing: " + e.getMessage());
    }
  }

  /**
   * Stores a file for an organisation and appends a ledger entry. If the same bytes are already
   * archived for this organisation, returns the existing document id and writes nothing.
   */
  public UUID store(Connection c, UUID org, byte[] data, String fileName, String mediaType, String actor) throws SQLException {
    String sha = put(data);
    lockOrg(c, org);
    var existing = Db.one(c, "select id from documents where org_id = ? and sha256 = ?", org, sha);
    if (existing != null) return (UUID) existing.get("id");

    int years = (int) Db.one(c, "select retention_years from organizations where id = ?", org).get("retentionYears");
    LocalDate retainUntil = LocalDate.of(LocalDate.now(ZoneOffset.UTC).getYear() + years, 12, 31);
    UUID id = Db.uuid7();
    Db.update(c, "insert into documents (id, org_id, sha256, size, media_type, file_name, retain_until, created_by) values (?,?,?,?,?,?,?,?)",
        id, org, sha, (long) data.length, mediaType, fileName, retainUntil, actor);

    var last = Db.one(c, "select entry_hash from archive_ledger where org_id = ? order by seq desc limit 1", org);
    String prev = last == null ? GENESIS : (String) last.get("entryHash");
    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    String entry = entryHash(prev, org, id, sha, actor, now);
    Db.update(c, "insert into archive_ledger (org_id, document_id, doc_sha256, actor, created_at, prev_hash, entry_hash) values (?,?,?,?,?,?,?)",
        org, id, sha, actor, now, prev, entry);
    return id;
  }

  public static String entryHash(String prev, UUID org, UUID doc, String sha, String actor, Instant at) {
    return Hashes.sha256(String.join("\n", prev, org.toString(), doc.toString(), sha, actor, at.toString()));
  }

  /** Recomputes the chain and re-hashes every file. */
  public Verification verify(Connection c, UUID org) throws SQLException {
    var problems = new ArrayList<String>();
    String prev = GENESIS;
    int n = 0;
    for (Map<String, Object> e : Db.query(c, "select * from archive_ledger where org_id = ? order by seq", org)) {
      n++;
      String sha = (String) e.get("docSha256");
      if (!prev.equals(e.get("prevHash"))) problems.add("ledger " + e.get("seq") + ": chain broken (prev hash mismatch)");
      String expect = entryHash((String) e.get("prevHash"), org, (UUID) e.get("documentId"), sha, (String) e.get("actor"), (Instant) e.get("createdAt"));
      if (!expect.equals(e.get("entryHash"))) problems.add("ledger " + e.get("seq") + ": entry hash mismatch");
      try {
        read(sha);
      } catch (TamperedException t) {
        problems.add("ledger " + e.get("seq") + ": " + t.getMessage());
      }
      prev = (String) e.get("entryHash");
    }
    long docs = (long) Db.one(c, "select count(*) as n from documents where org_id = ?", org).get("n");
    if (docs != n) problems.add(docs + " documents but " + n + " ledger entries");
    return new Verification(problems.isEmpty(), n, problems, prev);
  }

  static void lockOrg(Connection c, UUID org) throws SQLException {
    Db.query(c, "select pg_advisory_xact_lock(hashtextextended(?, 0))", "ledger:" + org);
  }

  public Path root() { return root; }
}
