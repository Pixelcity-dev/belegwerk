// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.invoices;

import com.fasterxml.jackson.databind.JsonNode;
import dev.pixelcity.belegwerk.Json;
import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.audit.Audit;
import dev.pixelcity.belegwerk.auth.Auth;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.edition.Edition;
import dev.pixelcity.belegwerk.engine.Generator;
import dev.pixelcity.belegwerk.engine.InvoiceData;
import dev.pixelcity.belegwerk.engine.Report;
import dev.pixelcity.belegwerk.engine.Validator;
import dev.pixelcity.belegwerk.mail.Mailer;
import dev.pixelcity.belegwerk.web.Problem;
import jakarta.mail.MessagingException;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Outgoing invoices: drafts, live preview, finalising (gap-free number, official validation), lifecycle. */
public final class Outgoing {
  private final Db db;
  private final Archive archive;
  private final Validator validator;
  private final Edition edition;
  private final Mailer mailer;

  public Outgoing(Db db, Archive archive, Validator validator, Edition edition, Mailer mailer) {
    this.db = db;
    this.archive = archive;
    this.validator = validator;
    this.edition = edition;
    this.mailer = mailer;
  }

  public record Preview(Generator.Totals totals, Report report, java.util.List<String> missing) {}

  /** Seller and payment always come from the organisation; defaults fill what the draft leaves empty. */
  public static InvoiceData complete(Map<String, Object> org, InvoiceData d) {
    var seller = new InvoiceData.Party(s(org, "name"), s(org, "street"), s(org, "zip"), s(org, "city"), s(org, "country"),
        s(org, "vatId"), s(org, "taxId"), s(org, "email"), s(org, "contactName"), s(org, "contactPhone"), s(org, "contactEmail"));
    var payment = s(org, "iban") == null ? null : new InvoiceData.Payment(s(org, "iban"), s(org, "bic"), null);
    LocalDate issue = d.issueDate() != null ? d.issueDate() : LocalDate.now();
    boolean credit = "381".equals(d.typeCode());
    LocalDate due = d.dueDate() != null || credit ? d.dueDate() : issue.plusDays((Integer) org.get("paymentDays"));
    String terms = d.paymentTerms() != null && !d.paymentTerms().isBlank() ? d.paymentTerms() : s(org, "paymentTerms");
    return new InvoiceData(d.typeCode() == null ? "380" : d.typeCode(), d.number(), issue, due, d.deliveryDate(),
        d.periodStart(), d.periodEnd(), d.currency() == null ? "EUR" : d.currency(), d.buyerReference(), d.orderReference(),
        d.precedingInvoice(), d.precedingInvoiceDate(), terms, d.note(), seller, d.buyer(), payment, d.lines());
  }

  public Preview preview(UUID orgId, InvoiceData draft) {
    var org = db.one("select * from organizations where id = ?", orgId);
    InvoiceData d = complete(org, draft);
    if (d.number() == null) d = d.withNumber("ENTWURF");
    var missing = d.missing();
    Generator.Totals totals = d.lines() == null || d.lines().isEmpty() || missing.stream().anyMatch(m -> m.startsWith("lines")) ? null : Generator.totals(d);
    Report report = null;
    if (missing.isEmpty()) {
      byte[] xml = Generator.cii(d, "XRECHNUNG");
      report = validator.validate("preview.xml", xml, (Boolean) org.get("warningsAsErrors"));
    }
    return new Preview(totals, report, missing);
  }

  public Map<String, Object> create(UUID org, Auth.User u, InvoiceData d, UUID related) {
    return db.tx(c -> {
      UUID id = Db.uuid7();
      Db.update(c, "insert into invoices_outgoing (id, org_id, status, type_code, data, buyer_name, issue_date, related_invoice_id, created_by) "
          + "values (?,?, 'draft', ?,?,?,?,?,?)", id, org, d.typeCode() == null ? "380" : d.typeCode(), Db.jsonb(d),
          d.buyer() == null ? null : d.buyer().name(), d.issueDate(), related, u.id());
      Audit.log(c, org, u.id(), u.label(), "invoice.draft_created", id.toString(), Map.of(), null);
      return get(c, org, id);
    });
  }

  public Map<String, Object> update(UUID org, UUID id, Auth.User u, InvoiceData d) {
    return db.tx(c -> {
      var inv = lock(c, org, id);
      if (!"draft".equals(inv.get("status"))) throw new Problem(409, "not_draft", "Only drafts can be edited");
      Db.update(c, "update invoices_outgoing set data = ?, type_code = ?, buyer_name = ?, issue_date = ?, updated_at = now() where id = ?",
          Db.jsonb(d.withNumber(null)), d.typeCode() == null ? "380" : d.typeCode(), d.buyer() == null ? null : d.buyer().name(), d.issueDate(), id);
      return get(c, org, id);
    });
  }

  public void deleteDraft(UUID org, UUID id, Auth.User u) {
    db.tx(c -> {
      var inv = lock(c, org, id);
      if (!"draft".equals(inv.get("status"))) throw new Problem(409, "not_draft", "Finalised invoices cannot be deleted; issue a credit note");
      Db.update(c, "delete from invoices_outgoing where id = ?", id);
      Audit.log(c, org, u.id(), u.label(), "invoice.draft_deleted", id.toString(), Map.of(), null);
      return null;
    });
  }

  /**
   * Assigns the next number, generates XRechnung XML and ZUGFeRD PDF, and requires both to pass the
   * official validator. Any failure rolls back, so no number is used up.
   * shortcut: generation runs while holding the per-org/year sequence row lock, which serialises
   * finalising per organisation (about 1 s each); move generation out of the lock if that becomes a bottleneck.
   */
  public Map<String, Object> finalise(UUID orgId, UUID id, Auth.User u, String ip) {
    return db.tx(c -> {
      var inv = lock(c, orgId, id);
      if (!"draft".equals(inv.get("status"))) throw new Problem(409, "not_draft", "Invoice is already finalised");
      Edition.require("invoices per month", edition.maxInvoicesPerMonth(), (long) Db.one(c, "select count(*) as n from invoices_outgoing "
          + "where org_id = ? and finalised_at >= date_trunc('month', now())", orgId).get("n"));
      var org = Db.one(c, "select * from organizations where id = ?", orgId);
      InvoiceData d = complete(org, Json.MAPPER.treeToValue((JsonNode) inv.get("data"), InvoiceData.class));
      int year = d.issueDate().getYear();
      Db.update(c, "insert into number_sequences (org_id, year) values (?, ?) on conflict do nothing", orgId, year);
      long n = ((Number) Db.one(c, "update number_sequences set next_value = next_value + 1, updated_at = now() "
          + "where org_id = ? and year = ? returning next_value - 1 as n", orgId, year).get("n")).longValue();
      d = d.withNumber(formatNumber((String) org.get("numberPattern"), year, n));
      var missing = d.missing();
      if (!missing.isEmpty()) throw new Problem(422, "incomplete", "Missing fields: " + String.join(", ", missing), Map.of("missing", missing));

      boolean strict = (Boolean) org.get("warningsAsErrors");
      byte[] cii = Generator.cii(d, "XRECHNUNG");
      boolean ubl = "UBL".equals(org.get("xmlSyntax"));
      byte[] xml = ubl ? Generator.ublFromCii(cii) : cii;
      byte[] pdf = Generator.zugferdPdf(d, "EN16931", "de");
      Report rx = validator.validate(d.number() + ".xml", xml, strict);
      Report rp = validator.validate(d.number() + ".pdf", pdf, strict);
      if (!rx.valid()) throw new Problem(422, "validation_failed", "The XRechnung did not pass the official validation", Map.of("report", rx));
      if (!rp.valid()) throw new Problem(422, "validation_failed", "The ZUGFeRD PDF did not pass the official validation", Map.of("report", rp));

      var totals = Generator.totals(d);
      if ("381".equals(d.typeCode()) && inv.get("relatedInvoiceId") != null) {
        // Serialise per original and refuse to credit more than it was worth.
        var orig = Db.one(c, "select gross from invoices_outgoing where id = ? and org_id = ? for update", inv.get("relatedInvoiceId"), orgId);
        if (orig != null && orig.get("gross") != null) {
          var credited = (java.math.BigDecimal) Db.one(c, "select coalesce(sum(gross), 0) as s from invoices_outgoing "
              + "where org_id = ? and related_invoice_id = ? and type_code = '381' and status <> 'draft' and id <> ?",
              orgId, inv.get("relatedInvoiceId"), id).get("s");
          if (credited.add(totals.gross()).compareTo((java.math.BigDecimal) orig.get("gross")) > 0) {
            throw new Problem(409, "credit_exceeds_invoice", "Credit notes would exceed the amount of the original invoice");
          }
        }
      }

      String actor = u.label();
      UUID xmlDoc = archive.store(c, orgId, xml, d.number() + (ubl ? "-ubl.xml" : "-cii.xml"), "application/xml", actor);
      UUID pdfDoc = archive.store(c, orgId, pdf, d.number() + ".pdf", "application/pdf", actor);
      UUID reportId = saveReport(c, orgId, "outgoing", rx, u.id());
      Db.update(c, "update invoices_outgoing set status = 'finalised', number = ?, data = ?, issue_date = ?, buyer_name = ?, "
              + "net = ?, vat = ?, gross = ?, currency = ?, xml_document_id = ?, pdf_document_id = ?, report_id = ?, "
              + "finalised_at = now(), finalised_by = ?, updated_at = now() where id = ?",
          d.number(), Db.jsonb(d), d.issueDate(), d.buyer().name(), totals.net(), totals.vat(), totals.gross(), d.currency(),
          xmlDoc, pdfDoc, reportId, u.id(), id);
      Audit.log(c, orgId, u.id(), actor, "invoice.finalised", id.toString(), Map.of("number", d.number()), ip);

      // A credit note for the full amount cancels the original.
      if ("381".equals(d.typeCode()) && inv.get("relatedInvoiceId") != null) {
        var orig = Db.one(c, "select gross from invoices_outgoing where id = ? and org_id = ?", inv.get("relatedInvoiceId"), orgId);
        if (orig != null && orig.get("gross") != null && totals.gross().compareTo((java.math.BigDecimal) orig.get("gross")) == 0) {
          Db.update(c, "update invoices_outgoing set status = 'cancelled', updated_at = now() where id = ?", inv.get("relatedInvoiceId"));
          Audit.log(c, orgId, u.id(), actor, "invoice.cancelled", inv.get("relatedInvoiceId").toString(), Map.of("creditNote", d.number()), ip);
        }
      }
      return get(c, orgId, id);
    });
  }

  public Map<String, Object> setStatus(UUID org, UUID id, Auth.User u, String status, String ip) {
    return db.tx(c -> {
      var inv = lock(c, org, id);
      String from = (String) inv.get("status");
      boolean ok = ("sent".equals(status) && "finalised".equals(from)) || ("paid".equals(status) && ("finalised".equals(from) || "sent".equals(from)));
      if (!ok) throw new Problem(409, "invalid_transition", "Cannot change status from " + from + " to " + status);
      Db.update(c, "update invoices_outgoing set status = ?, updated_at = now() where id = ?", status, id);
      Audit.log(c, org, u.id(), u.label(), "invoice." + status, id.toString(), Map.of("from", from), ip);
      return get(c, org, id);
    });
  }

  public Map<String, Object> duplicate(UUID org, UUID id, Auth.User u) {
    var inv = db.one("select data from invoices_outgoing where id = ? and org_id = ?", id, org);
    if (inv == null) throw Problem.notFound();
    InvoiceData d = Json.MAPPER.convertValue(inv.get("data"), InvoiceData.class);
    var copy = new InvoiceData("380", null, LocalDate.now(), null, null, null, null, d.currency(), d.buyerReference(),
        d.orderReference(), null, null, null, d.note(), null, d.buyer(), null, d.lines());
    return create(org, u, copy, null);
  }

  public Map<String, Object> creditNote(UUID org, UUID id, Auth.User u) {
    var inv = db.one("select * from invoices_outgoing where id = ? and org_id = ?", id, org);
    if (inv == null) throw Problem.notFound();
    if (!Set.of("finalised", "sent", "paid").contains(inv.get("status")) || !"380".equals(inv.get("typeCode"))) {
      throw new Problem(409, "invalid_transition", "Credit notes can only be issued for finalised invoices");
    }
    InvoiceData d = Json.MAPPER.convertValue(inv.get("data"), InvoiceData.class);
    var cn = new InvoiceData("381", null, LocalDate.now(), null, d.deliveryDate(), d.periodStart(), d.periodEnd(), d.currency(),
        d.buyerReference(), d.orderReference(), d.number(), d.issueDate(), d.paymentTerms(), null, null, d.buyer(), null, d.lines());
    return create(org, u, cn, id);
  }

  /**
   * Emails the ZUGFeRD PDF to the buyer through the instance's SMTP server. Moves a finalised invoice
   * to "sent"; an invoice already sent or paid can be re-sent (for example after a bounce) without
   * changing its status. Never touches the archived files themselves, only reads and attaches them.
   */
  public Map<String, Object> sendEmail(UUID orgId, UUID id, Auth.User u, String ip) throws MessagingException {
    var inv = db.one("select * from invoices_outgoing where id = ? and org_id = ?", id, orgId);
    if (inv == null) throw Problem.notFound();
    String status = (String) inv.get("status");
    if (!Set.of("finalised", "sent", "paid").contains(status)) throw new Problem(409, "invalid_transition", "Only finalised invoices can be emailed");
    var smtp = db.one("select enabled, host, port, encryption, username, password_enc, from_email, from_name from smtp_settings where id");
    if (!(Boolean) smtp.get("enabled")) {
      throw new Problem(503, "smtp_not_configured", "No outgoing mail server is configured; ask the instance operator to set one up under Verwaltung");
    }
    InvoiceData d = Json.MAPPER.convertValue(inv.get("data"), InvoiceData.class);
    String toEmail = d.buyer() == null ? null : d.buyer().email();
    if (toEmail == null || toEmail.isBlank()) throw Problem.bad("no_buyer_email", "The buyer has no email address on file");
    byte[] pdf = archive.read((String) db.one("select sha256 from documents where id = ?", inv.get("pdfDocumentId")).get("sha256"));

    boolean en = "en".equals(u.language());
    String number = (String) inv.get("number");
    String subject = (en ? "Your invoice " : "Ihre Rechnung ") + number;
    String seller = d.seller() == null ? "" : "\n" + d.seller().name();
    String body = en
        ? "Dear Sir or Madam,\n\nplease find the invoice " + number + " attached.\n\nKind regards," + seller
        : "Sehr geehrte Damen und Herren,\n\nanbei erhalten Sie die Rechnung " + number + ".\n\nMit freundlichen Grüßen," + seller;
    mailer.send(smtp, toEmail, d.buyer().name(), subject, body, new Mailer.Attachment(number + ".pdf", "application/pdf", pdf));

    if ("finalised".equals(status)) setStatus(orgId, id, u, "sent", ip);
    db.tx(c -> { Audit.log(c, orgId, u.id(), u.label(), "invoice.emailed", id.toString(), Map.of("to", toEmail), ip); return null; });
    return db.one("select * from invoices_outgoing where id = ? and org_id = ?", id, orgId);
  }

  public static UUID saveReport(Connection c, UUID org, String source, Report r, UUID user) throws SQLException {
    UUID id = Db.uuid7();
    Db.update(c, "insert into validation_reports (id, org_id, source, file_name, sha256, verdict, container, syntax, profile, engine, errors, warnings, issues, created_by) "
            + "values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)", id, org, source, r.fileName(), r.sha256(), r.verdict(), r.container(), r.syntax(),
        r.profile(), r.engine(), (int) r.errors(), (int) r.warnings(), Db.jsonb(r.issues()), user);
    return id;
  }

  /** Pattern tokens: {YYYY}, {YY}, and a run of N for the zero-padded counter, e.g. RE-{YYYY}-{NNNN}. */
  public static String formatNumber(String pattern, int year, long n) {
    Matcher m = COUNTER.matcher(pattern);
    if (!m.find()) throw Problem.bad("invalid_pattern", "Number pattern needs a counter like {NNNN}");
    String counter = String.format("%0" + (m.group().length() - 2) + "d", n);
    return pattern.replace(m.group(), counter).replace("{YYYY}", String.valueOf(year)).replace("{YY}", String.format("%02d", year % 100));
  }

  public static boolean validPattern(String p) { return p != null && p.length() <= 40 && COUNTER.matcher(p).find(); }

  private static final Pattern COUNTER = Pattern.compile("\\{N+}");

  private static Map<String, Object> lock(Connection c, UUID org, UUID id) throws SQLException {
    var inv = Db.one(c, "select * from invoices_outgoing where id = ? and org_id = ? for update", id, org);
    if (inv == null) throw Problem.notFound();
    return inv;
  }

  public static Map<String, Object> get(Connection c, UUID org, UUID id) throws SQLException {
    var inv = Db.one(c, "select * from invoices_outgoing where id = ? and org_id = ?", id, org);
    if (inv == null) throw Problem.notFound();
    return inv;
  }

  private static String s(Map<String, Object> m, String k) {
    Object v = m.get(k);
    return v == null || v.toString().isBlank() ? null : v.toString();
  }
}
