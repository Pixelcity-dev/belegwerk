// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import dev.pixelcity.belegwerk.Config;
import dev.pixelcity.belegwerk.Json;
import dev.pixelcity.belegwerk.TestDb;
import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.archive.AuditExport;
import dev.pixelcity.belegwerk.audit.Audit;
import dev.pixelcity.belegwerk.auth.Crypto;
import dev.pixelcity.belegwerk.edition.Edition;
import dev.pixelcity.belegwerk.engine.Report;
import dev.pixelcity.belegwerk.engine.TestEnv;
import dev.pixelcity.belegwerk.inbox.Inbox;
import dev.pixelcity.belegwerk.inbox.MailPoller;
import dev.pixelcity.belegwerk.invoices.Outgoing;
import dev.pixelcity.belegwerk.mail.Mailer;
import io.javalin.Javalin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/** End-to-end API flows against a real PostgreSQL and the real validator. Tests run in order and share state. */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ApiTest {
  static Javalin app;
  static String base;
  static Path data;
  static Client owner, member;
  static String org;
  static String finalisedId;
  // 9 invoices per month: the earlier tests finalise 8, so exactly one more fits. Members 4: owner, Max, 2 invitations.
  static final Edition EDITION = new Edition("test", 4, 9, 1, 1);
  @RegisterExtension
  static GreenMailExtension smtp = new GreenMailExtension(ServerSetupTest.SMTP);

  record Res(int status, JsonNode json, byte[] bytes) {}

  static final class Client {
    final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    Res send(String method, String path, Object body) throws Exception {
      var b = HttpRequest.newBuilder(URI.create(base + path)).header("X-Belegwerk-Request", "1");
      if (body == null) b.method(method, HttpRequest.BodyPublishers.noBody());
      else b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(Json.MAPPER.writeValueAsString(body)));
      return res(http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray()));
    }

    Res get(String path) throws Exception { return send("GET", path, null); }

    Res upload(String path, String name, byte[] content) throws Exception {
      String boundary = "bwtest" + System.nanoTime();
      var out = new ByteArrayOutputStream();
      out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"" + name + "\"\r\n"
          + "Content-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
      out.write(content);
      out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
      var req = HttpRequest.newBuilder(URI.create(base + path)).header("X-Belegwerk-Request", "1")
          .header("Content-Type", "multipart/form-data; boundary=" + boundary).POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build();
      return res(http.send(req, HttpResponse.BodyHandlers.ofByteArray()));
    }

    static Res res(HttpResponse<byte[]> r) throws Exception {
      String ct = r.headers().firstValue("Content-Type").orElse("");
      JsonNode j = ct.contains("json") && r.body().length > 0 ? Json.MAPPER.readTree(r.body()) : null;
      return new Res(r.statusCode(), j, r.body());
    }
  }

  @BeforeAll
  static void start() throws Exception {
    data = Files.createTempDirectory("bw-api");
    var db = TestDb.db();
    db.update("truncate users, organizations cascade"); // ApiTest owns the setup flow
    var cfg = new Config("", "", "", data, Path.of(System.getProperty("kosit.config.dir")), data.resolve("web"), 0,
        "http://localhost", true, 10, false, "", "https://cloud.beispiel.invalid", Crypto.token().substring(0, 32).getBytes(StandardCharsets.US_ASCII));
    var validator = TestEnv.validator();
    var archive = new Archive(data.resolve("archive"));
    var inbox = new Inbox(db, archive, validator, cfg.maxUploadBytes());
    var mailer = new Mailer(cfg.masterKey());
    var api = new Api(cfg, db, archive, validator, new Outgoing(db, archive, validator, EDITION, mailer), inbox,
        new MailPoller(db, inbox, cfg.masterKey(), cfg.maxUploadBytes()), Crypto.signingKey(data.resolve("keys")), EDITION, mailer);
    app = api.create().start(0);
    base = "http://localhost:" + app.port();
    owner = new Client();
    member = new Client();
  }

  @AfterAll
  static void stop() { app.stop(); }

  static Map<String, Object> sampleDraft() throws Exception {
    var s = Json.MAPPER.readValue(ApiTest.class.getResourceAsStream("/sample-invoice.json"), Map.class);
    s.remove("seller");
    s.remove("payment");
    s.remove("number");
    return s;
  }

  @Test @Order(1)
  void setupOnceThenLogin() throws Exception {
    assertTrue(owner.get("/api/v1/setup").json().get("needed").asBoolean());
    var r = owner.send("POST", "/api/v1/setup", Map.of("name", "Erika Mustermann", "email", "erika@beispiel.invalid",
        "password", "korrekt-pferd-batterie", "organisation", "Beispiel Software GmbH"));
    assertEquals(201, r.status());
    org = r.json().get("org").asText();
    assertEquals(409, new Client().send("POST", "/api/v1/setup", Map.of("name", "x", "email", "x@x.invalid", "password", "aaaaaaaaaaaaaa", "organisation", "x")).status());
    assertEquals("owner", owner.get("/api/v1/me").json().get("orgs").get(0).get("role").asText());
    assertEquals(401, new Client().send("POST", "/api/v1/auth/login", Map.of("email", "erika@beispiel.invalid", "password", "wrong-password-1")).status());
  }

  @Test @Order(2)
  void csrfHeaderIsRequired() throws Exception {
    var req = HttpRequest.newBuilder(URI.create(base + "/api/v1/auth/logout")).POST(HttpRequest.BodyPublishers.noBody()).build();
    assertEquals(403, owner.http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode());
  }

  @Test @Order(3)
  void settingsAreValidated() throws Exception {
    assertEquals("invalid_iban", owner.send("PATCH", "/api/v1/orgs/" + org, Map.of("iban", "DE00120300000000202051")).json().get("code").asText());
    var r = owner.send("PATCH", "/api/v1/orgs/" + org, Map.ofEntries(Map.entry("street", "Musterstraße 1"), Map.entry("zip", "10115"),
        Map.entry("city", "Berlin"), Map.entry("vatId", "DE123456789"), Map.entry("email", "rechnung@beispiel.invalid"),
        Map.entry("contactName", "Erika Mustermann"), Map.entry("contactPhone", "+49 30 1234567"), Map.entry("contactEmail", "erika@beispiel.invalid"),
        Map.entry("iban", "DE02 1203 0000 0000 2020 51"), Map.entry("bic", "BYLADEM1001"), Map.entry("paymentTerms", "Zahlbar innerhalb von 30 Tagen.")));
    assertEquals(200, r.status(), () -> r.json().toString());
    assertEquals("DE02120300000000202051", r.json().get("iban").asText());
  }

  @Test @Order(4)
  void previewShowsTotalsAndOfficialVerdict() throws Exception {
    var r = owner.send("POST", "/api/v1/orgs/" + org + "/invoices/preview", sampleDraft());
    assertEquals(200, r.status(), () -> r.json().toString());
    assertEquals("1817.48", r.json().get("totals").get("gross").asText());
    assertEquals("valid", r.json().get("report").get("verdict").asText(), () -> r.json().get("report").toString());
  }

  @Test @Order(5)
  void finaliseProducesValidXRechnungAndZugferd() throws Exception {
    var draft = owner.send("POST", "/api/v1/orgs/" + org + "/invoices", sampleDraft());
    assertEquals(201, draft.status());
    finalisedId = draft.json().get("id").asText();
    var fin = owner.send("POST", "/api/v1/orgs/" + org + "/invoices/" + finalisedId + "/finalise", null);
    assertEquals(200, fin.status(), () -> fin.json().toString());
    assertEquals("RE-2026-0001", fin.json().get("number").asText());
    assertEquals("finalised", fin.json().get("status").asText());
    assertEquals(409, owner.send("PUT", "/api/v1/orgs/" + org + "/invoices/" + finalisedId, sampleDraft()).status(), "finalised invoices are immutable");

    var xml = owner.get("/api/v1/orgs/" + org + "/documents/" + fin.json().get("xmlDocumentId").asText() + "/download");
    var pdf = owner.get("/api/v1/orgs/" + org + "/documents/" + fin.json().get("pdfDocumentId").asText() + "/download");
    Report rx = TestEnv.validator().validate("x.xml", xml.bytes(), false), rp = TestEnv.validator().validate("x.pdf", pdf.bytes(), false);
    assertEquals("valid", rx.verdict(), rx.issues()::toString);
    assertEquals("valid", rp.verdict(), rp.issues()::toString);
    var view = owner.get("/api/v1/orgs/" + org + "/documents/" + fin.json().get("pdfDocumentId").asText() + "/view");
    assertTrue(new String(view.bytes(), StandardCharsets.UTF_8).contains("RE-2026-0001"));
  }

  @Test @Order(6)
  void numbersAreGapFreeUnderConcurrency() throws Exception {
    var ids = new ArrayList<String>();
    for (int i = 0; i < 6; i++) ids.add(owner.send("POST", "/api/v1/orgs/" + org + "/invoices", sampleDraft()).json().get("id").asText());
    var pool = Executors.newFixedThreadPool(6);
    var futures = new ArrayList<Future<Res>>();
    for (String id : ids) futures.add(pool.submit(() -> owner.send("POST", "/api/v1/orgs/" + org + "/invoices/" + id + "/finalise", null)));
    var numbers = new HashSet<String>();
    for (var f : futures) numbers.add(f.get().json().get("number").asText());
    pool.shutdown();
    var expected = new HashSet<String>();
    for (int n = 2; n <= 7; n++) expected.add(String.format("RE-2026-%04d", n));
    assertEquals(expected, numbers);
  }

  @Test @Order(7)
  void creditNoteCancelsTheOriginal() throws Exception {
    var cn = owner.send("POST", "/api/v1/orgs/" + org + "/invoices/" + finalisedId + "/credit-note", null);
    assertEquals(201, cn.status());
    assertEquals("RE-2026-0001", cn.json().get("data").get("precedingInvoice").asText());
    var fin = owner.send("POST", "/api/v1/orgs/" + org + "/invoices/" + cn.json().get("id").asText() + "/finalise", null);
    assertEquals(200, fin.status(), () -> fin.json().toString());
    assertEquals("cancelled", owner.get("/api/v1/orgs/" + org + "/invoices/" + finalisedId).json().get("status").asText());
  }

  @Test @Order(8)
  void inboxDeduplicatesAndEnforcesFourEyes() throws Exception {
    byte[] xml = Files.readAllBytes(Path.of(System.getProperty("kosit.suite.dir"), "instances/standard/01.01a-INVOICE_ubl.xml"));
    var up = owner.upload("/api/v1/orgs/" + org + "/inbox", "lieferant.xml", xml);
    assertEquals(201, up.status(), () -> up.json().toString());
    assertEquals("created", up.json().get(0).get("outcome").asText());
    assertEquals("valid", up.json().get(0).get("verdict").asText());
    String item = up.json().get(0).get("id").asText();
    assertEquals("duplicate", owner.upload("/api/v1/orgs/" + org + "/inbox", "again.xml", xml).json().get(0).get("outcome").asText());

    owner.send("PATCH", "/api/v1/orgs/" + org, Map.of("fourEyes", true));
    assertEquals("in_review", owner.send("POST", "/api/v1/orgs/" + org + "/inbox/" + item + "/approve", null).json().get("status").asText());
    assertEquals("four_eyes", owner.send("POST", "/api/v1/orgs/" + org + "/inbox/" + item + "/approve", null).json().get("code").asText());

    String link = owner.send("POST", "/api/v1/orgs/" + org + "/invitations", Map.of("email", "max@beispiel.invalid", "role", "member")).json().get("link").asText();
    String token = link.substring(link.lastIndexOf('/') + 1);
    assertEquals("member", member.get("/api/v1/invitations/" + token).json().get("role").asText());
    assertEquals(204, member.send("POST", "/api/v1/invitations/" + token + "/accept", Map.of("name", "Max Muster", "password", "noch-ein-langes-passwort")).status());
    assertEquals("approved", member.send("POST", "/api/v1/orgs/" + org + "/inbox/" + item + "/approve", null).json().get("status").asText());
  }

  @Test @Order(9)
  void rolesAreEnforced() throws Exception {
    assertEquals(403, member.send("PATCH", "/api/v1/orgs/" + org, Map.of("name", "Hijack")).status());
    assertEquals(403, member.get("/api/v1/orgs/" + org + "/audit").status());
    assertEquals(404, member.get("/api/v1/orgs/00000000-0000-7000-8000-000000000000/inbox").status());
    assertEquals(401, new Client().get("/api/v1/orgs/" + org + "/inbox").status());
  }

  @Test @Order(10)
  void archiveVerifiesAndExportRoundTrips() throws Exception {
    var v = owner.send("POST", "/api/v1/orgs/" + org + "/archive/verify", null);
    assertTrue(v.json().get("ok").asBoolean(), () -> v.json().toString());
    var zip = owner.get("/api/v1/orgs/" + org + "/archive/export");
    assertEquals(200, zip.status());
    Path f = data.resolve("export.zip");
    Files.write(f, zip.bytes());
    var res = AuditExport.verify(f);
    assertTrue(res.ok(), res.problems()::toString);
    assertEquals(v.json().get("checked").asInt(), ((Number) res.summary().get("documents")).intValue());

    // rebuild the ZIP with one document changed: verification must name it
    Path g = data.resolve("tampered.zip");
    try (var zin = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip.bytes()));
         var zout = new java.util.zip.ZipOutputStream(Files.newOutputStream(g))) {
      java.util.zip.ZipEntry e;
      boolean changed = false;
      while ((e = zin.getNextEntry()) != null) {
        byte[] b = zin.readAllBytes();
        if (!changed && e.getName().startsWith("documents/") && e.getName().endsWith(".xml")) {
          b = new String(b, StandardCharsets.UTF_8).replaceFirst("1817.48", "1917.48").getBytes(StandardCharsets.UTF_8);
          changed = true;
        }
        zout.putNextEntry(new java.util.zip.ZipEntry(e.getName()));
        zout.write(b);
        zout.closeEntry();
      }
      assertTrue(changed);
    }
    var bad = AuditExport.verify(g);
    assertFalse(bad.ok());
    assertTrue(bad.problems().stream().anyMatch(x -> x.startsWith("checksum mismatch: documents/")), bad.problems()::toString);
  }

  @Test @Order(11)
  void publicValidatorNeedsNoLogin() throws Exception {
    var r = new Client().upload("/api/v1/public/validate", "x.xml",
        Files.readAllBytes(Path.of(System.getProperty("kosit.suite.dir"), "instances/standard/01.01a-INVOICE_uncefact.xml")));
    assertEquals(200, r.status(), () -> new String(r.bytes()));
    assertEquals("valid", r.json().get("verdict").asText());
  }

  @Test @Order(12)
  void auditChainIsIntact() {
    assertEquals(List.of(), TestDb.db().tx(Audit::verify));
  }
  @Test @Order(13)
  void twoFactorLoginWithReplayProtectionAndRecoveryCodes() throws Exception {
    var u = new Client();
    assertEquals(200, u.send("POST", "/api/v1/auth/login", Map.of("email", "max@beispiel.invalid", "password", "noch-ein-langes-passwort")).status());
    String secret = u.send("POST", "/api/v1/me/2fa/start", null).json().get("secret").asText();
    byte[] key = dev.pixelcity.belegwerk.auth.Totp.decode(secret);
    long now = java.time.Instant.now().getEpochSecond() / 30;
    assertEquals("invalid_code", u.send("POST", "/api/v1/me/2fa/enable", Map.of("code", "000000")).json().get("code").asText());
    var enabled = u.send("POST", "/api/v1/me/2fa/enable", Map.of("code", dev.pixelcity.belegwerk.auth.Totp.code(key, now)));
    assertEquals(200, enabled.status(), () -> enabled.json().toString());
    String recovery = enabled.json().get("recoveryCodes").get(0).asText();
    assertEquals(8, enabled.json().get("recoveryCodes").size());

    var login = Map.of("email", "max@beispiel.invalid", "password", "noch-ein-langes-passwort");
    assertEquals("totp_required", new Client().send("POST", "/api/v1/auth/login", login).json().get("code").asText());
    var withWrong = new java.util.HashMap<String, Object>(login);
    withWrong.put("code", "123456");
    assertEquals("invalid_code", new Client().send("POST", "/api/v1/auth/login", withWrong).json().get("code").asText());
    var good = new java.util.HashMap<String, Object>(login);
    good.put("code", dev.pixelcity.belegwerk.auth.Totp.code(key, now + 1)); // next step: allowed drift, newer than the one used to enable
    assertEquals(200, new Client().send("POST", "/api/v1/auth/login", good).status());
    assertEquals("invalid_code", new Client().send("POST", "/api/v1/auth/login", good).json().get("code").asText(), "a code works only once");
    var rec = new java.util.HashMap<String, Object>(login);
    rec.put("code", recovery);
    assertEquals(200, new Client().send("POST", "/api/v1/auth/login", rec).status());
    assertEquals("invalid_code", new Client().send("POST", "/api/v1/auth/login", rec).json().get("code").asText(), "a recovery code works only once");

    var off = new java.util.HashMap<String, Object>();
    off.put("password", "noch-ein-langes-passwort");
    off.put("code", enabled.json().get("recoveryCodes").get(1).asText()); // a recovery code also authorises turning 2FA off
    assertEquals(204, u.send("POST", "/api/v1/me/2fa/disable", off).status());
    assertEquals(200, new Client().send("POST", "/api/v1/auth/login", login).status());
  }

  @Test @Order(14)
  void editionLimitsStopCreatingButNeverReading() throws Exception {
    // invoices per month: the 9th passes, the 10th is refused with 402, nothing is numbered
    String path = "/api/v1/orgs/" + org + "/invoices";
    String a = owner.send("POST", path, sampleDraft()).json().get("id").asText();
    assertEquals(200, owner.send("POST", path + "/" + a + "/finalise", null).status());
    String b = owner.send("POST", path, sampleDraft()).json().get("id").asText();
    var refused = owner.send("POST", path + "/" + b + "/finalise", null);
    assertEquals(402, refused.status());
    assertEquals("limit_reached", refused.json().get("code").asText());
    assertEquals("draft", owner.get(path + "/" + b).json().get("status").asText());

    // members: owner + Max + 2 pending invitations = 4; the 3rd invitation is refused
    var inv = "/api/v1/orgs/" + org + "/invitations";
    assertEquals(201, owner.send("POST", inv, Map.of("email", "p1@beispiel.invalid", "role", "viewer")).status());
    assertEquals(201, owner.send("POST", inv, Map.of("email", "p2@beispiel.invalid", "role", "viewer")).status());
    assertEquals(402, owner.send("POST", inv, Map.of("email", "p3@beispiel.invalid", "role", "viewer")).status());

    // mailboxes: one allowed
    var mb = Map.of("name", "A", "host", "imap.beispiel.invalid", "port", 993, "username", "u", "password", "p");
    assertEquals(201, owner.send("POST", "/api/v1/orgs/" + org + "/mailboxes", mb).status());
    assertEquals(402, owner.send("POST", "/api/v1/orgs/" + org + "/mailboxes", mb).status());

    // usage is visible, and reading still works at the limit
    var info = owner.get("/api/v1/orgs/" + org + "/edition").json();
    assertEquals("test", info.get("name").asText());
    assertEquals(9, info.get("limits").get("invoicesPerMonth").get("used").asInt());
    assertEquals(200, owner.get(path).status());
    assertEquals(200, owner.get("/api/v1/orgs/" + org + "/archive/export").status());
  }

  @Test @Order(15)
  void operatorAdminIsRestrictedAndActionsAreAudited() throws Exception {
    assertEquals(403, member.get("/api/v1/admin/overview").status());
    assertEquals(403, member.get("/api/v1/admin/users").status());
    assertEquals(401, new Client().get("/api/v1/admin/orgs").status());
    var ov = owner.get("/api/v1/admin/overview").json();
    assertEquals("test", ov.get("edition").asText());
    assertTrue(ov.get("users").asInt() >= 2);
    assertTrue(owner.get("/api/v1/admin/orgs").json().get(0).has("invoicesThisMonth"));
    assertTrue(owner.send("POST", "/api/v1/admin/orgs/" + org + "/verify", null).json().get("ok").asBoolean());

    // a user who lost the authenticator: operator resets 2FA, the user is signed out and can log in with the password
    var max = new Client();
    var creds = Map.of("email", "max@beispiel.invalid", "password", "noch-ein-langes-passwort");
    assertEquals(200, max.send("POST", "/api/v1/auth/login", creds).status());
    String secret = max.send("POST", "/api/v1/me/2fa/start", null).json().get("secret").asText();
    long step = java.time.Instant.now().getEpochSecond() / 30;
    assertEquals(200, max.send("POST", "/api/v1/me/2fa/enable", Map.of("code", dev.pixelcity.belegwerk.auth.Totp.code(dev.pixelcity.belegwerk.auth.Totp.decode(secret), step))).status());
    String maxId = null;
    for (var u : owner.get("/api/v1/admin/users").json()) if (u.get("email").asText().equals("max@beispiel.invalid")) maxId = u.get("id").asText();
    assertNotNull(maxId);
    assertEquals(204, owner.send("POST", "/api/v1/admin/users/" + maxId + "/reset-2fa", null).status());
    assertEquals(401, max.get("/api/v1/me").status(), "sessions are revoked");
    assertEquals(200, new Client().send("POST", "/api/v1/auth/login", creds).status());
    assertEquals(204, owner.send("POST", "/api/v1/admin/users/" + maxId + "/unlock", null).status());
    assertEquals(404, owner.send("POST", "/api/v1/admin/users/00000000-0000-7000-8000-000000000000/unlock", null).status());
    assertEquals(java.util.List.of(), TestDb.db().tx(Audit::verify));
    assertEquals(2L, TestDb.db().one("select count(*) as n from audit_log where action in ('admin.user_unlocked', 'admin.two_factor_reset')").get("n"));
  }

  @Test @Order(16)
  void smtpSettingsAndInvoiceSendEmail() throws Exception {
    // operator-only, and refuses clearly before it is set up. A fresh login, not the shared `member`
    // client: an earlier test (operator 2FA reset) revokes every session of that same user account.
    var nonOperator = new Client();
    assertEquals(200, nonOperator.send("POST", "/api/v1/auth/login", Map.of("email", "max@beispiel.invalid", "password", "noch-ein-langes-passwort")).status());
    assertEquals(403, nonOperator.get("/api/v1/admin/mail").status());
    assertFalse(owner.get("/api/v1/orgs/" + org + "/smtp-status").json().get("enabled").asBoolean());
    String finalised = null;
    for (var i : owner.get("/api/v1/orgs/" + org + "/invoices?status=finalised").json()) { finalised = i.get("id").asText(); break; }
    assertNotNull(finalised, "an earlier test leaves at least one finalised invoice");
    var blocked = owner.send("POST", "/api/v1/orgs/" + org + "/invoices/" + finalised + "/send-email", null);
    assertEquals(503, blocked.status());
    assertEquals("smtp_not_configured", blocked.json().get("code").asText());

    // enabling without the required fields first is refused; nothing is half-configured silently
    assertEquals(400, owner.send("PUT", "/api/v1/admin/mail", Map.of("enabled", true)).status());
    assertEquals(204, owner.send("PUT", "/api/v1/admin/mail", Map.ofEntries(Map.entry("host", "127.0.0.1"), Map.entry("port", smtp.getSmtp().getPort()),
        Map.entry("encryption", "none"), Map.entry("fromEmail", "rechnung@beispiel.invalid"), Map.entry("fromName", "Beispiel Software GmbH"))).status());
    assertEquals(204, owner.send("PUT", "/api/v1/admin/mail", Map.of("enabled", true)).status());
    assertFalse(owner.get("/api/v1/admin/mail").json().has("passwordEnc"), "the password is never exposed");

    var test = owner.send("POST", "/api/v1/admin/mail/test", null);
    assertTrue(test.json().get("ok").asBoolean(), () -> test.json().toString());
    assertTrue(owner.get("/api/v1/orgs/" + org + "/smtp-status").json().get("enabled").asBoolean());
    assertEquals(1, smtp.getReceivedMessages().length);

    // a finalised invoice can be emailed to its buyer; status moves to sent, the PDF arrives attached
    var before = owner.get("/api/v1/orgs/" + org + "/invoices/" + finalised).json();
    assertEquals("finalised", before.get("status").asText());
    var sentRes = owner.send("POST", "/api/v1/orgs/" + org + "/invoices/" + finalised + "/send-email", null);
    assertEquals(200, sentRes.status(), () -> sentRes.json().toString());
    assertEquals("sent", sentRes.json().get("status").asText());
    assertEquals(2, smtp.getReceivedMessages().length);
    var invoiceMail = smtp.getReceivedMessages()[1];
    assertEquals("einkauf@kunde.invalid", ((jakarta.mail.internet.InternetAddress) invoiceMail.getAllRecipients()[0]).getAddress());
    assertTrue(invoiceMail.getContentType().startsWith("multipart/"));

    // re-sending an already-sent invoice is allowed (for example after a bounce) and does not change its status again
    assertEquals("sent", owner.send("POST", "/api/v1/orgs/" + org + "/invoices/" + finalised + "/send-email", null).json().get("status").asText());
    assertEquals(3, smtp.getReceivedMessages().length);

    // a draft has no number or archived PDF yet and cannot be emailed
    var draft = owner.send("POST", "/api/v1/orgs/" + org + "/invoices", sampleDraft()).json().get("id").asText();
    assertEquals(409, owner.send("POST", "/api/v1/orgs/" + org + "/invoices/" + draft + "/send-email", null).status());

    assertEquals(java.util.List.of(), TestDb.db().tx(Audit::verify));
    assertEquals(2L, TestDb.db().one("select count(*) as n from audit_log where action = 'invoice.emailed' and org_id = ?::uuid", org).get("n"));
  }
}
