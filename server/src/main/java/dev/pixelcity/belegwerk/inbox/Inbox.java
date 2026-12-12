// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.inbox;

import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.audit.Audit;
import dev.pixelcity.belegwerk.auth.Auth;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.engine.Detect;
import dev.pixelcity.belegwerk.engine.Report;
import dev.pixelcity.belegwerk.engine.Validator;
import dev.pixelcity.belegwerk.invoices.Outgoing;
import dev.pixelcity.belegwerk.web.Problem;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Incoming invoices: ingest (upload, mail), validate, archive, de-duplicate, approve or reject. */
public final class Inbox {
  public static final int MAX_ZIP_ENTRIES = 500;
  public static final long MAX_ZIP_TOTAL = 200L * 1024 * 1024;

  private final Db db;
  private final Archive archive;
  private final Validator validator;
  private final long maxFile;

  public Inbox(Db db, Archive archive, Validator validator, long maxFileBytes) {
    this.db = db;
    this.archive = archive;
    this.validator = validator;
    this.maxFile = maxFileBytes;
  }

  /** outcome: created | duplicate | skipped. */
  public record Ingested(String fileName, String outcome, UUID id, String verdict, UUID duplicateOf, String reason) {}

  /** A named file from an upload, a mail attachment or a ZIP entry. */
  public record InFile(String name, byte[] bytes) {}

  public List<Ingested> ingest(UUID org, String source, UUID mailboxId, InFile file, Auth.User user, String actor) {
    var out = new ArrayList<Ingested>();
    for (InFile f : expand(file, maxFile)) {
      if (f.bytes() == null) {
        out.add(new Ingested(f.name(), "skipped", null, null, null, "too_large_or_unsupported"));
        continue;
      }
      out.add(ingestOne(org, source, mailboxId, f, user, actor));
    }
    return out;
  }

  private Ingested ingestOne(UUID org, String source, UUID mailboxId, InFile f, Auth.User user, String actor) {
    boolean strict = (Boolean) db.one("select warnings_as_errors from organizations where id = ?", org).get("warningsAsErrors");
    Report r = validator.validate(f.name(), f.bytes(), strict); // outside the transaction: may take a second
    return db.tx(c -> {
      UUID doc = archive.store(c, org, f.bytes(), f.name(), Detect.isPdf(f.bytes()) ? "application/pdf" : "application/xml", actor);
      var same = Db.one(c, "select id from invoices_incoming where org_id = ? and document_id = ?", org, doc);
      if (same != null) return new Ingested(f.name(), "duplicate", (UUID) same.get("id"), r.verdict(), (UUID) same.get("id"), "same_file");

      var s = r.summary();
      UUID dupOf = null;
      if (s != null && s.number() != null && s.issueDate() != null && s.grossAmount() != null) {
        var dup = Db.one(c, "select id from invoices_incoming where org_id = ? and number = ? and issue_date = ? and gross = ? "
                + "and coalesce(seller_vat_id, seller_name, '') = coalesce(?, ?, '') order by created_at limit 1",
            org, s.number(), s.issueDate(), s.grossAmount(), s.sellerVatId(), s.sellerName());
        if (dup != null) dupOf = (UUID) dup.get("id");
      }
      UUID reportId = Outgoing.saveReport(c, org, "inbox", r, user == null ? null : user.id());
      UUID id = Db.uuid7();
      Db.update(c, "insert into invoices_incoming (id, org_id, status, verdict, source, mailbox_id, file_name, document_id, report_id, "
              + "number, issue_date, seller_name, seller_vat_id, gross, currency, duplicate_of, created_by) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
          id, org, r.valid() ? "valid" : "invalid", r.verdict(), source, mailboxId, f.name(), doc, reportId,
          s == null ? null : s.number(), s == null ? null : s.issueDate(), s == null ? null : s.sellerName(),
          s == null ? null : s.sellerVatId(), s == null ? null : s.grossAmount(), s == null ? null : s.currency(), dupOf,
          user == null ? null : user.id());
      Audit.log(c, org, user == null ? null : user.id(), actor, "inbox.received", id.toString(),
          Map.of("source", source, "verdict", r.verdict()), null);
      return new Ingested(f.name(), "created", id, r.verdict(), dupOf, null);
    });
  }

  /**
   * Approves an item. With four-eyes on, the first approval moves it to in_review and a second,
   * different member must approve.
   */
  public Map<String, Object> approve(UUID org, UUID id, Auth.User u, String ip) {
    return db.tx(c -> {
      var item = lock(c, org, id);
      String status = (String) item.get("status");
      if (!List.of("valid", "invalid", "in_review").contains(status)) throw new Problem(409, "invalid_transition", "Item is already " + status);
      if ("invalid".equals(status)) throw new Problem(409, "invalid_invoice", "Invalid invoices cannot be approved; reject them and ask the supplier for a corrected invoice");
      boolean fourEyes = (Boolean) Db.one(c, "select four_eyes from organizations where id = ?", org).get("fourEyes");
      if (fourEyes && "valid".equals(status)) {
        Db.update(c, "update invoices_incoming set status = 'in_review', first_approved_by = ?, updated_at = now() where id = ?", u.id(), id);
        Audit.log(c, org, u.id(), u.label(), "inbox.first_approval", id.toString(), Map.of(), ip);
      } else {
        if (fourEyes && u.id().equals(item.get("firstApprovedBy"))) {
          throw new Problem(409, "four_eyes", "A second, different person must approve this invoice");
        }
        Db.update(c, "update invoices_incoming set status = 'approved', decided_by = ?, decided_at = now(), updated_at = now() where id = ?", u.id(), id);
        Audit.log(c, org, u.id(), u.label(), "inbox.approved", id.toString(), Map.of(), ip);
      }
      return Db.one(c, "select * from invoices_incoming where id = ?", id);
    });
  }

  public Map<String, Object> reject(UUID org, UUID id, Auth.User u, String reason, String ip) {
    if (reason == null || reason.isBlank()) throw Problem.bad("reason_required", "A reason is required");
    return db.tx(c -> {
      var item = lock(c, org, id);
      if (List.of("approved", "rejected").contains(item.get("status"))) throw new Problem(409, "invalid_transition", "Item is already " + item.get("status"));
      Db.update(c, "update invoices_incoming set status = 'rejected', reject_reason = ?, decided_by = ?, decided_at = now(), updated_at = now() where id = ?",
          reason.strip(), u.id(), id);
      Audit.log(c, org, u.id(), u.label(), "inbox.rejected", id.toString(), Map.of("reason", reason.strip()), ip);
      return Db.one(c, "select * from invoices_incoming where id = ?", id);
    });
  }

  private static Map<String, Object> lock(java.sql.Connection c, UUID org, UUID id) throws java.sql.SQLException {
    var item = Db.one(c, "select * from invoices_incoming where id = ? and org_id = ? for update", id, org);
    if (item == null) throw Problem.notFound();
    return item;
  }

  /**
   * Expands a ZIP into its files (one level, no nested archives). Entry names are used for display
   * only, never as paths. Limits: {@link #MAX_ZIP_ENTRIES}, {@link #MAX_ZIP_TOTAL}, and the per-file
   * limit on uncompressed size; any breach rejects the whole ZIP so a zip bomb is never inflated.
   * Unsupported entries come back with null bytes and are reported as skipped.
   */
  public static List<InFile> expand(InFile f, long maxFile) {
    if (!isZip(f.bytes())) return List.of(f);
    var out = new ArrayList<InFile>();
    long total = 0;
    try (var zin = new ZipInputStream(new ByteArrayInputStream(f.bytes()))) {
      ZipEntry e;
      int entries = 0;
      while ((e = zin.getNextEntry()) != null) {
        if (++entries > MAX_ZIP_ENTRIES) throw Problem.bad("zip_too_many_files", "ZIP has more than " + MAX_ZIP_ENTRIES + " entries");
        // every entry is read with a bound, also skipped ones: otherwise closeEntry() would inflate it unbounded
        byte[] data = readBounded(zin, maxFile);
        String name = e.getName().replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        if (data == null) throw Problem.bad("zip_entry_too_large", "ZIP entry " + name + " exceeds the upload limit");
        total += data.length;
        if (total > MAX_ZIP_TOTAL) throw Problem.bad("zip_too_large", "ZIP content exceeds " + MAX_ZIP_TOTAL / (1024 * 1024) + " MB");
        if (e.isDirectory() || name.isEmpty() || name.startsWith(".") || e.getName().startsWith("__MACOSX")) continue;
        boolean supported = name.toLowerCase().matches(".*\\.(xml|pdf)$");
        out.add(new InFile(name, supported ? data : null));
      }
    } catch (IOException ex) {
      throw Problem.bad("zip_invalid", "ZIP could not be read: " + ex.getMessage());
    }
    return out;
  }

  private static byte[] readBounded(ZipInputStream in, long max) throws IOException {
    var buf = new ByteArrayOutputStream();
    byte[] chunk = new byte[8192];
    long n = 0;
    int r;
    while ((r = in.read(chunk)) > 0) {
      n += r;
      if (n > max) return null;
      buf.write(chunk, 0, r);
    }
    return buf.toByteArray();
  }

  static boolean isZip(byte[] b) { return b.length > 3 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4; }
}
