// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.web;

import com.fasterxml.jackson.databind.JsonNode;
import dev.pixelcity.belegwerk.Config;
import dev.pixelcity.belegwerk.Json;
import dev.pixelcity.belegwerk.Main;
import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.archive.AuditExport;
import dev.pixelcity.belegwerk.audit.Audit;
import dev.pixelcity.belegwerk.auth.Auth;
import dev.pixelcity.belegwerk.auth.Crypto;
import dev.pixelcity.belegwerk.auth.Totp;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.edition.Edition;
import dev.pixelcity.belegwerk.engine.Detect;
import dev.pixelcity.belegwerk.engine.Generator;
import dev.pixelcity.belegwerk.engine.Hashes;
import dev.pixelcity.belegwerk.engine.InvoiceData;
import dev.pixelcity.belegwerk.engine.Report;
import dev.pixelcity.belegwerk.engine.Validator;
import dev.pixelcity.belegwerk.inbox.Inbox;
import dev.pixelcity.belegwerk.inbox.MailPoller;
import dev.pixelcity.belegwerk.invoices.Outgoing;
import dev.pixelcity.belegwerk.mail.Mailer;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.UploadedFile;
import io.javalin.http.staticfiles.Location;
import io.javalin.json.JavalinJackson;
import org.mustangproject.ZUGFeRD.ZUGFeRDImporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.security.KeyPair;
import java.sql.Connection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static io.javalin.apibuilder.ApiBuilder.delete;
import static io.javalin.apibuilder.ApiBuilder.get;
import static io.javalin.apibuilder.ApiBuilder.patch;
import static io.javalin.apibuilder.ApiBuilder.path;
import static io.javalin.apibuilder.ApiBuilder.post;
import static io.javalin.apibuilder.ApiBuilder.put;

/** REST API v1 and the static dashboard. Errors are application/problem+json. */
public final class Api {
  private static final Logger log = LoggerFactory.getLogger(Api.class);
  static final String COOKIE = "bw_session";
  static final String CSRF_HEADER = "X-Belegwerk-Request";

  private final Config cfg;
  private final Db db;
  private final Archive archive;
  private final Validator validator;
  private final Outgoing outgoing;
  private final Inbox inbox;
  private final MailPoller mail;
  private final KeyPair signing;
  private final Edition edition;
  private final Mailer mailer;
  private final RateLimit loginLimit = new RateLimit(20, 10 * 60_000);
  private final RateLimit publicLimit = new RateLimit(30, 60 * 60_000);

  public Api(Config cfg, Db db, Archive archive, Validator validator, Outgoing outgoing, Inbox inbox, MailPoller mail, KeyPair signing, Edition edition, Mailer mailer) {
    this.cfg = cfg;
    this.db = db;
    this.archive = archive;
    this.validator = validator;
    this.outgoing = outgoing;
    this.inbox = inbox;
    this.mail = mail;
    this.signing = signing;
    this.edition = edition;
    this.mailer = mailer;
  }

  record OrgCtx(UUID org, String role, Auth.User user) {}

  public Javalin create() {
    return Javalin.create(c -> {
      c.jsonMapper(new JavalinJackson(Json.MAPPER, false));
      c.http.maxRequestSize = cfg.maxUploadBytes() * 5;
      c.startup.showJavalinBanner = false;
      if (Files.isDirectory(cfg.webDir())) {
        c.staticFiles.add(sf -> {
          sf.hostedPath = "/";
          sf.directory = cfg.webDir().toAbsolutePath().toString();
          sf.location = Location.EXTERNAL;
        });
        c.spaRoot.addFile("/", cfg.webDir().resolve("index.html").toAbsolutePath().toString(), Location.EXTERNAL);
      }
      c.routes.before(this::securityHeaders);
      c.routes.exception(Problem.class, (e, ctx) -> problem(ctx, e.status, e.code, e.getMessage(), e.extra));
      c.routes.exception(Archive.TamperedException.class, (e, ctx) -> {
        log.error("archive integrity: {}", e.getMessage());
        problem(ctx, 500, "archive_tampered", e.getMessage(), Map.of());
      });
      c.routes.exception(Exception.class, (e, ctx) -> {
        log.error("unhandled {} {}", ctx.method(), ctx.path(), e);
        problem(ctx, 500, "internal", "Internal error", Map.of());
      });
      c.routes.apiBuilder(this::routes);
    });
  }

  private void routes() {
    get("/api/health", ctx -> ctx.json(Map.of("status", "ok", "version", Main.VERSION, "validator", validator.engineName(),
        "database", db.one("select 1 as ok") != null)));
    path("/api/v1", () -> {
      get("setup", ctx -> ctx.json(Map.of("needed", setupNeeded(), "publicValidator", cfg.publicValidator(),
          "sourceUrl", cfg.sourceUrl().isBlank() ? "" : cfg.sourceUrl())));
      post("setup", this::setup);
      post("auth/login", this::login);
      post("auth/logout", this::logout);
      get("me", ctx -> ctx.json(me(user(ctx))));
      patch("me", this::updateMe);
      post("me/password", this::changePassword);
      path("admin", () -> {
        get("overview", this::adminOverview);
        get("users", ctx -> { operator(ctx); ctx.json(db.query("select u.id, u.name, u.email, u.is_operator, u.totp_enabled, u.locked_until, u.failed_logins, u.created_at, "
            + "(select count(*) from memberships m where m.user_id = u.id) as orgs from users u order by u.created_at")); });
        post("users/{uid}/unlock", this::adminUnlock);
        post("users/{uid}/reset-2fa", this::adminReset2fa);
        get("orgs", this::adminOrgs);
        post("orgs/{oid}/verify", ctx -> {
          var u = operator(ctx);
          UUID oid = uuid(ctx.pathParam("oid"));
          found(db.one("select id from organizations where id = ?", oid));
          ctx.json(integrityCheck(oid, u.label()));
        });
        get("mail", this::adminMailGet);
        put("mail", this::adminMailUpdate);
        post("mail/test", this::adminMailTest);
      });
      post("me/2fa/start", this::twoFactorStart);
      post("me/2fa/enable", this::twoFactorEnable);
      post("me/2fa/disable", this::twoFactorDisable);
      get("me/sessions", ctx -> ctx.json(db.query("select id, ip, user_agent, created_at, expires_at, id = ? as current from sessions "
          + "where user_id = ? and expires_at > now() order by created_at desc", Auth.sessionId(ctx.cookie(COOKIE)), user(ctx).id())));
      delete("me/sessions/{sid}", ctx -> {
        var u = user(ctx);
        db.update("delete from sessions where id = ? and user_id = ?", ctx.pathParam("sid"), u.id());
        ctx.status(204);
      });
      get("invitations/{token}", this::invitation);
      post("invitations/{token}/accept", this::acceptInvitation);
      post("public/validate", this::publicValidate);
      get("sample-invoice", ctx -> ctx.json(sample()));

      path("orgs/{org}", () -> {
        get("", ctx -> ctx.json(db.one("select * from organizations where id = ?", org(ctx, "read").org)));
        patch("", this::updateOrg);
        get("dashboard", this::dashboard);
        post("validate", this::validate);
        get("reports", this::reports);
        get("reports/{id}", ctx -> {
          var o = org(ctx, "read");
          ctx.json(found(db.one("select * from validation_reports where id = ? and org_id = ?", id(ctx), o.org)));
        });

        get("invoices", this::invoices);
        post("invoices", ctx -> {
          var o = org(ctx, "invoices.write");
          ctx.status(201).json(outgoing.create(o.org, o.user, body(ctx, InvoiceData.class), null));
        });
        post("invoices/preview", ctx -> ctx.json(outgoing.preview(org(ctx, "invoices.write").org, body(ctx, InvoiceData.class))));
        get("invoices/{id}", ctx -> {
          var o = org(ctx, "read");
          ctx.json(db.tx(c -> withReport(c, Outgoing.get(c, o.org, id(ctx)))));
        });
        put("invoices/{id}", ctx -> {
          var o = org(ctx, "invoices.write");
          ctx.json(outgoing.update(o.org, id(ctx), o.user, body(ctx, InvoiceData.class)));
        });
        delete("invoices/{id}", ctx -> {
          var o = org(ctx, "invoices.write");
          outgoing.deleteDraft(o.org, id(ctx), o.user);
          ctx.status(204);
        });
        post("invoices/{id}/finalise", ctx -> {
          var o = org(ctx, "invoices.write");
          ctx.json(outgoing.finalise(o.org, id(ctx), o.user, ip(ctx)));
        });
        post("invoices/{id}/status", ctx -> {
          var o = org(ctx, "invoices.write");
          ctx.json(outgoing.setStatus(o.org, id(ctx), o.user, field(ctx, "status"), ip(ctx)));
        });
        post("invoices/{id}/duplicate", ctx -> {
          var o = org(ctx, "invoices.write");
          ctx.status(201).json(outgoing.duplicate(o.org, id(ctx), o.user));
        });
        post("invoices/{id}/credit-note", ctx -> {
          var o = org(ctx, "invoices.write");
          ctx.status(201).json(outgoing.creditNote(o.org, id(ctx), o.user));
        });
        post("invoices/{id}/send-email", ctx -> {
          var o = org(ctx, "invoices.write");
          try {
            ctx.json(outgoing.sendEmail(o.org, id(ctx), o.user, ip(ctx)));
          } catch (jakarta.mail.MessagingException e) {
            throw new Problem(502, "smtp_send_failed", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
          }
        });

        get("inbox", this::inboxList);
        post("inbox", this::inboxUpload);
        get("inbox/{id}", ctx -> {
          var o = org(ctx, "read");
          var item = found(db.one("select i.*, u1.name as first_approved_by_name, u2.name as decided_by_name from invoices_incoming i "
              + "left join users u1 on u1.id = i.first_approved_by left join users u2 on u2.id = i.decided_by where i.id = ? and i.org_id = ?", id(ctx), o.org));
          ctx.json(db.tx(c -> withReport(c, item)));
        });
        post("inbox/{id}/approve", ctx -> {
          var o = org(ctx, "inbox.decide");
          ctx.json(inbox.approve(o.org, id(ctx), o.user, ip(ctx)));
        });
        post("inbox/{id}/reject", ctx -> {
          var o = org(ctx, "inbox.decide");
          ctx.json(inbox.reject(o.org, id(ctx), o.user, field(ctx, "reason"), ip(ctx)));
        });

        get("documents", this::documents);
        get("documents/{id}/download", ctx -> {
          var d = document(ctx, "read");
          sendFile(ctx, archive.read((String) d.get("sha256")), (String) d.get("mediaType"), (String) d.get("fileName"));
        });
        get("documents/{id}/view", ctx -> {
          var d = document(ctx, "read");
          ctx.header("Content-Security-Policy", "sandbox; default-src 'none'; style-src 'unsafe-inline'; img-src data:; frame-ancestors 'self'");
          ctx.header("X-Frame-Options", "SAMEORIGIN");
          ctx.contentType("text/html; charset=utf-8").result(Generator.renderHtml(invoiceXml(archive.read((String) d.get("sha256"))), lang(ctx)));
        });
        get("documents/{id}/readable.pdf", ctx -> {
          var d = document(ctx, "read");
          byte[] pdf = Generator.renderPdf(invoiceXml(archive.read((String) d.get("sha256"))), lang(ctx));
          sendFile(ctx, pdf, "application/pdf", baseName((String) d.get("fileName")) + "-lesbar.pdf");
        });
        get("documents/{id}/ubl", ctx -> {
          var d = document(ctx, "read");
          byte[] xml = invoiceXml(archive.read((String) d.get("sha256")));
          if (!"CII".equals(Detect.inspect(xml).syntax())) throw Problem.bad("not_cii", "Only CII invoices can be converted to UBL");
          sendFile(ctx, Generator.ublFromCii(xml), "application/xml", baseName((String) d.get("fileName")) + "-ubl.xml");
        });
        post("archive/verify", ctx -> {
          var o = org(ctx, "read");
          ctx.json(integrityCheck(o.org, o.user.label()));
        });
        get("archive/checks", ctx -> ctx.json(db.query("select * from integrity_checks where org_id = ? order by created_at desc limit 20", org(ctx, "read").org)));
        get("archive/export", this::auditExport);
        get("edition", this::editionInfo);
        get("smtp-status", ctx -> {
          org(ctx, "read");
          ctx.json(Map.of("enabled", db.one("select enabled from smtp_settings where id").get("enabled")));
        });
        get("archive/info", ctx -> {
          var o = org(ctx, "read");
          var m = new LinkedHashMap<String, Object>(db.one("select count(*) as files, coalesce(sum(size), 0) as bytes, min(created_at) as first, "
              + "max(retain_until) as retain_until_max from documents where org_id = ?", o.org));
          m.put("fingerprint", AuditExport.fingerprint(signing.getPublic().getEncoded()));
          m.put("retentionYears", db.one("select retention_years from organizations where id = ?", o.org).get("retentionYears"));
          ctx.json(m);
        });

        get("members", ctx -> ctx.json(db.query("select u.id, u.name, u.email, m.role, m.created_at from memberships m join users u on u.id = m.user_id "
            + "where m.org_id = ? order by u.name", org(ctx, "read").org)));
        patch("members/{userId}", this::changeRole);
        delete("members/{userId}", this::removeMember);
        get("invitations", ctx -> ctx.json(db.query("select id, email, role, expires_at, created_at from invitations where org_id = ? "
            + "and accepted_at is null and expires_at > now() order by created_at desc", org(ctx, "members.manage").org)));
        post("invitations", this::invite);
        delete("invitations/{iid}", ctx -> {
          var o = org(ctx, "members.manage");
          db.tx(c -> {
            Db.update(c, "update invitations set expires_at = now(), updated_at = now() where id = ? and org_id = ?", ctx.pathParam("iid"), o.org);
            Audit.log(c, o.org, o.user.id(), o.user.label(), "member.invitation_revoked", null, Map.of(), ip(ctx));
            return null;
          });
          ctx.status(204);
        });

        get("mailboxes", ctx -> ctx.json(db.query("select id, name, host, port, tls, username, folder, processed_folder, poll_minutes, enabled, "
            + "last_poll_at, last_error, processed_count, created_at from mailboxes where org_id = ? order by name", org(ctx, "settings.manage").org)));
        post("mailboxes", this::createMailbox);
        patch("mailboxes/{id}", this::updateMailbox);
        delete("mailboxes/{id}", ctx -> {
          var o = org(ctx, "settings.manage");
          db.tx(c -> {
            Db.update(c, "delete from mailboxes where id = ? and org_id = ?", id(ctx), o.org);
            Audit.log(c, o.org, o.user.id(), o.user.label(), "mailbox.deleted", id(ctx).toString(), Map.of(), ip(ctx));
            return null;
          });
          ctx.status(204);
        });
        post("mailboxes/{id}/test", ctx -> {
          var o = org(ctx, "settings.manage");
          var mb = found(db.one("select * from mailboxes where id = ? and org_id = ?", id(ctx), o.org));
          try {
            requireMasterKey();
            mail.test(mb);
            ctx.json(Map.of("ok", true));
          } catch (jakarta.mail.MessagingException e) {
            ctx.json(Map.of("ok", false, "error", String.valueOf(e.getMessage())));
          }
        });
        post("mailboxes/{id}/poll", ctx -> {
          var o = org(ctx, "settings.manage");
          found(db.one("select id from mailboxes where id = ? and org_id = ?", id(ctx), o.org));
          requireMasterKey();
          int n = mail.poll(id(ctx));
          ctx.json(Map.of("ingested", n, "mailbox", db.one("select last_poll_at, last_error, processed_count from mailboxes where id = ?", id(ctx))));
        });

        get("audit", ctx -> {
          var o = org(ctx, "audit.read");
          long before = ctx.queryParam("before") == null ? Long.MAX_VALUE : Long.parseLong(ctx.queryParam("before"));
          ctx.json(db.query("select seq, actor, action, target, detail, ip, created_at, entry_hash from audit_log where org_id = ? and seq < ? "
              + "order by seq desc limit 100", o.org, before));
        });
      });
    });
  }

  // ---------- auth ----------

  private boolean setupNeeded() { return db.one("select count(*) as n from users").get("n").equals(0L); }

  private void setup(Context ctx) {
    JsonNode b = json(ctx);
    String email = text(b, "email").toLowerCase(), name = text(b, "name"), pw = text(b, "password");
    String orgName = text(b, "organisation");
    checkPassword(pw);
    checkEmail(email);
    String hash = Crypto.hashPassword(pw);
    var created = db.tx(c -> {
      Db.query(c, "select pg_advisory_xact_lock(hashtextextended('setup', 0))");
      if (!Db.one(c, "select count(*) as n from users").get("n").equals(0L)) throw new Problem(409, "setup_done", "Setup has already been completed");
      UUID uid = Db.uuid7(), org = Db.uuid7();
      Db.update(c, "insert into users (id, email, name, password_hash, language, is_operator) values (?,?,?,?,?, true)",
          uid, email, name, hash, b.path("language").asText("de").equals("en") ? "en" : "de");
      Db.update(c, "insert into organizations (id, name) values (?, ?)", org, orgName);
      Db.update(c, "insert into memberships (org_id, user_id, role) values (?, ?, 'owner')", org, uid);
      Audit.log(c, org, uid, name + " <" + email + ">", "instance.setup", org.toString(), Map.of(), ip(ctx));
      return Map.of("token", Auth.createSession(c, uid, ip(ctx), ctx.userAgent()), "org", org);
    });
    setCookie(ctx, (String) created.get("token"));
    ctx.status(201).json(Map.of("org", created.get("org")));
  }

  private void login(Context ctx) {
    if (!loginLimit.allow("login:" + ip(ctx))) throw new Problem(429, "rate_limited", "Too many attempts; try again later");
    JsonNode b = json(ctx);
    String email = b.path("email").asText("").strip().toLowerCase(), pw = b.path("password").asText("");
    var u = db.one("select id, password_hash, locked_until, totp_enabled, totp_secret_enc, totp_last_step from users where email = ?", email);
    if (u == null) {
      Crypto.burnPasswordCheck(pw);
      throw new Problem(401, "invalid_credentials", "Email or password is wrong");
    }
    UUID uid = (UUID) u.get("id");
    if (u.get("lockedUntil") != null && ((Instant) u.get("lockedUntil")).isAfter(Instant.now())) {
      throw new Problem(401, "invalid_credentials", "Email or password is wrong");
    }
    if (!Crypto.checkPassword(pw, (String) u.get("passwordHash"))) {
      registerFailure(uid);
      throw new Problem(401, "invalid_credentials", "Email or password is wrong");
    }
    if ((Boolean) u.get("totpEnabled")) {
      String code = b.path("code").asText("").strip();
      if (code.isEmpty()) throw new Problem(401, "totp_required", "A verification code is required");
      if (!secondFactor(uid, u, code)) {
        registerFailure(uid); // wrong codes count toward the lockout like wrong passwords
        throw new Problem(401, "invalid_code", "The verification code is wrong or was already used");
      }
    }
    String token = db.tx(c -> {
      Db.update(c, "update users set failed_logins = 0, locked_until = null where id = ?", uid);
      Audit.log(c, null, uid, email, "auth.login", null, Map.of(), ip(ctx));
      return Auth.createSession(c, uid, ip(ctx), ctx.userAgent());
    });
    setCookie(ctx, token);
    ctx.json(me(Auth.userForToken(db, token)));
  }

  private void registerFailure(UUID uid) {
    db.update("update users set failed_logins = failed_logins + 1, locked_until = case when failed_logins + 1 >= ? then now() + make_interval(mins => ?) end where id = ?",
        Auth.MAX_FAILED_LOGINS, (int) Auth.LOCKOUT.toMinutes(), uid);
  }

  /** A 6-digit TOTP (each time step usable once) or a single-use recovery code. u needs totpSecretEnc and totpLastStep. */
  private boolean secondFactor(UUID uid, Map<String, Object> u, String code) {
    String compact = code.replaceAll("\\s", "");
    if (compact.matches("\\d{6}")) {
      long step = Totp.verify(Crypto.decrypt(cfg.masterKey(), (byte[]) u.get("totpSecretEnc")), compact, Instant.now());
      return step > 0 && db.update("update users set totp_last_step = ? where id = ? and totp_last_step < ?", step, uid, step) == 1;
    }
    String hash = Hashes.sha256(compact.replace("-", "").toLowerCase());
    return db.tx(c -> {
      var row = Db.one(c, "select recovery_codes from users where id = ? for update", uid);
      var left = new ArrayList<String>();
      boolean found = false;
      for (JsonNode n : (JsonNode) row.get("recoveryCodes")) {
        if (!found && n.asText().equals(hash)) found = true;
        else left.add(n.asText());
      }
      if (found) Db.update(c, "update users set recovery_codes = ? where id = ?", Db.jsonb(left), uid);
      return found;
    });
  }

  private void twoFactorStart(Context ctx) {
    var u = user(ctx);
    requireMasterKey();
    String secret = Totp.newSecret();
    int n = db.update("update users set totp_secret_enc = ?, totp_last_step = 0, updated_at = now() where id = ? and not totp_enabled",
        Crypto.encrypt(cfg.masterKey(), secret), u.id());
    if (n == 0) throw new Problem(409, "two_factor_active", "Two-factor authentication is already on");
    ctx.json(Map.of("secret", secret, "uri", Totp.uri("Belegwerk", u.email(), secret)));
  }

  private void twoFactorEnable(Context ctx) {
    var u = user(ctx);
    String code = field(ctx, "code").replaceAll("\\s", "");
    var row = db.one("select totp_secret_enc, totp_enabled from users where id = ?", u.id());
    if ((Boolean) row.get("totpEnabled")) throw new Problem(409, "two_factor_active", "Two-factor authentication is already on");
    if (row.get("totpSecretEnc") == null) throw new Problem(409, "two_factor_not_started", "Start the setup first");
    long step = Totp.verify(Crypto.decrypt(cfg.masterKey(), (byte[]) row.get("totpSecretEnc")), code, Instant.now());
    if (step < 0) throw new Problem(400, "invalid_code", "The verification code is wrong or was already used");
    var codes = new ArrayList<String>();
    var hashes = new ArrayList<String>();
    for (int i = 0; i < 8; i++) {
      String c = Crypto.token().replaceAll("[^A-Za-z0-9]", "").toLowerCase().substring(0, 10);
      codes.add(c.substring(0, 5) + "-" + c.substring(5));
      hashes.add(Hashes.sha256(c));
    }
    db.tx(c -> {
      Db.update(c, "update users set totp_enabled = true, totp_last_step = ?, recovery_codes = ?, updated_at = now() where id = ?", step, Db.jsonb(hashes), u.id());
      Audit.log(c, null, u.id(), u.label(), "user.two_factor_enabled", u.id().toString(), Map.of(), ip(ctx));
      return null;
    });
    ctx.json(Map.of("recoveryCodes", codes));
  }

  private void twoFactorDisable(Context ctx) {
    var u = user(ctx);
    JsonNode b = json(ctx);
    var row = db.one("select password_hash, totp_enabled, totp_secret_enc, totp_last_step from users where id = ?", u.id());
    if (!(Boolean) row.get("totpEnabled")) throw new Problem(409, "two_factor_inactive", "Two-factor authentication is off");
    if (!Crypto.checkPassword(b.path("password").asText(""), (String) row.get("passwordHash"))) throw new Problem(400, "wrong_password", "Current password is wrong");
    if (!secondFactor(u.id(), row, b.path("code").asText("").strip())) throw new Problem(400, "invalid_code", "The verification code is wrong or was already used");
    db.tx(c -> {
      Db.update(c, "update users set totp_enabled = false, totp_secret_enc = null, recovery_codes = '[]', updated_at = now() where id = ?", u.id());
      Audit.log(c, null, u.id(), u.label(), "user.two_factor_disabled", u.id().toString(), Map.of(), ip(ctx));
      return null;
    });
    ctx.status(204);
  }

  private void logout(Context ctx) {
    String t = ctx.cookie(COOKIE);
    if (t != null) db.update("delete from sessions where id = ?", Auth.sessionId(t));
    ctx.removeCookie(COOKIE, "/");
    ctx.status(204);
  }

  private Map<String, Object> me(Auth.User u) {
    var m = new LinkedHashMap<String, Object>();
    m.put("id", u.id());
    m.put("email", u.email());
    m.put("name", u.name());
    m.put("language", u.language());
    m.put("operator", u.operator());
    m.put("edition", edition.name());
    m.put("upgradeUrl", cfg.upgradeUrl());
    m.put("twoFactor", db.one("select totp_enabled from users where id = ?", u.id()).get("totpEnabled"));
    m.put("orgs", db.query("select o.id, o.name, m.role from memberships m join organizations o on o.id = m.org_id where m.user_id = ? order by o.name", u.id()));
    m.put("permissions", Auth.PERMISSIONS);
    return m;
  }

  private void updateMe(Context ctx) {
    var u = user(ctx);
    JsonNode b = json(ctx);
    String name = b.hasNonNull("name") ? text(b, "name") : u.name();
    String lang = b.path("language").asText(u.language());
    if (!Set.of("de", "en").contains(lang)) throw Problem.bad("invalid_language", "language must be de or en");
    db.tx(c -> {
      Db.update(c, "update users set name = ?, language = ?, updated_at = now() where id = ?", name, lang, u.id());
      Audit.log(c, null, u.id(), u.label(), "user.profile_updated", u.id().toString(), Map.of(), ip(ctx));
      return null;
    });
    ctx.json(me(Auth.userForToken(db, ctx.cookie(COOKIE))));
  }

  private void changePassword(Context ctx) {
    var u = user(ctx);
    JsonNode b = json(ctx);
    var row = db.one("select password_hash from users where id = ?", u.id());
    if (!Crypto.checkPassword(b.path("current").asText(""), (String) row.get("passwordHash"))) {
      throw new Problem(400, "wrong_password", "Current password is wrong");
    }
    String next = b.path("password").asText("");
    checkPassword(next);
    String hash = Crypto.hashPassword(next);
    String token = db.tx(c -> {
      Db.update(c, "update users set password_hash = ?, updated_at = now() where id = ?", hash, u.id());
      Db.update(c, "delete from sessions where user_id = ?", u.id()); // sign out everywhere, then rotate this session
      Audit.log(c, null, u.id(), u.label(), "user.password_changed", u.id().toString(), Map.of(), ip(ctx));
      return Auth.createSession(c, u.id(), ip(ctx), ctx.userAgent());
    });
    setCookie(ctx, token);
    ctx.status(204);
  }

  private void invitation(Context ctx) {
    var inv = found(db.one("select i.email, i.role, o.name as organisation, exists(select 1 from users u where u.email = i.email) as user_exists "
        + "from invitations i join organizations o on o.id = i.org_id where i.id = ? and i.accepted_at is null and i.expires_at > now()",
        Hashes.sha256(ctx.pathParam("token"))));
    ctx.json(inv);
  }

  private void acceptInvitation(Context ctx) {
    String tokenHash = Hashes.sha256(ctx.pathParam("token"));
    JsonNode b = json(ctx);
    Auth.User current = Auth.userForToken(db, ctx.cookie(COOKIE));
    String newToken = db.tx(c -> {
      var inv = Db.one(c, "select * from invitations where id = ? and accepted_at is null and expires_at > now() for update", tokenHash);
      if (inv == null) throw Problem.notFound();
      Edition.require("members", edition.maxMembers(), (long) Db.one(c, "select count(*) as n from memberships where org_id = ?", inv.get("orgId")).get("n"));
      String email = (String) inv.get("email");
      var existing = Db.one(c, "select id from users where email = ?", email);
      UUID uid;
      String session = null;
      if (existing != null) {
        if (current == null || !current.email().equals(email)) throw new Problem(409, "sign_in_first", "Sign in as " + email + " to accept this invitation");
        uid = current.id();
      } else {
        String pw = b.path("password").asText("");
        checkPassword(pw);
        uid = Db.uuid7();
        Db.update(c, "insert into users (id, email, name, password_hash, language) values (?,?,?,?,?)", uid, email, text(b, "name"),
            Crypto.hashPassword(pw), b.path("language").asText("de").equals("en") ? "en" : "de");
        session = Auth.createSession(c, uid, ip(ctx), ctx.userAgent());
      }
      Db.update(c, "insert into memberships (org_id, user_id, role) values (?,?,?) on conflict (org_id, user_id) do nothing",
          inv.get("orgId"), uid, inv.get("role"));
      Db.update(c, "update invitations set accepted_at = now(), updated_at = now() where id = ?", tokenHash);
      Audit.log(c, (UUID) inv.get("orgId"), uid, email, "member.joined", uid.toString(), Map.of("role", inv.get("role")), ip(ctx));
      return session;
    });
    if (newToken != null) setCookie(ctx, newToken);
    ctx.status(204);
  }

  // ---------- organisation ----------

  private static final Map<String, String> ORG_TEXT = Map.ofEntries(
      Map.entry("name", "name"), Map.entry("street", "street"), Map.entry("zip", "zip"), Map.entry("city", "city"),
      Map.entry("country", "country"), Map.entry("vatId", "vat_id"), Map.entry("taxId", "tax_id"), Map.entry("email", "email"),
      Map.entry("contactName", "contact_name"), Map.entry("contactPhone", "contact_phone"), Map.entry("contactEmail", "contact_email"),
      Map.entry("iban", "iban"), Map.entry("bic", "bic"), Map.entry("paymentTerms", "payment_terms"),
      Map.entry("numberPattern", "number_pattern"), Map.entry("xmlSyntax", "xml_syntax"));
  private static final Map<String, String> ORG_INT = Map.of("paymentDays", "payment_days", "retentionYears", "retention_years");
  private static final Map<String, String> ORG_BOOL = Map.of("warningsAsErrors", "warnings_as_errors", "fourEyes", "four_eyes");

  private void updateOrg(Context ctx) {
    var o = org(ctx, "settings.manage");
    JsonNode b = json(ctx);
    var sets = new ArrayList<String>();
    var vals = new ArrayList<Object>();
    var changed = new ArrayList<String>();
    b.fieldNames().forEachRemaining(f -> {
      JsonNode v = b.get(f);
      if (ORG_TEXT.containsKey(f)) {
        String s = v.isNull() ? null : v.asText().strip();
        if (s != null && s.isEmpty()) s = null;
        if (s != null && s.length() > 300) throw Problem.bad("too_long", f + " is too long");
        switch (f) {
          case "name" -> { if (s == null) throw Problem.bad("required", "name is required"); }
          case "iban" -> { if (s != null) { s = s.replace(" ", "").toUpperCase(); if (!validIban(s)) throw Problem.bad("invalid_iban", "IBAN checksum is wrong"); } }
          case "numberPattern" -> { if (!Outgoing.validPattern(s)) throw Problem.bad("invalid_pattern", "Number pattern needs a counter like {NNNN}"); }
          case "xmlSyntax" -> { if (!Set.of("CII", "UBL").contains(String.valueOf(s))) throw Problem.bad("invalid_syntax", "xmlSyntax must be CII or UBL"); }
          case "country" -> { if (s == null || !s.matches("[A-Z]{2}")) throw Problem.bad("invalid_country", "country must be an ISO 3166 alpha-2 code"); }
          default -> { }
        }
        sets.add(ORG_TEXT.get(f) + " = ?");
        vals.add(s);
        changed.add(f);
      } else if (ORG_INT.containsKey(f)) {
        if (!v.canConvertToInt()) throw Problem.bad("invalid_number", f + " must be a number");
        sets.add(ORG_INT.get(f) + " = ?");
        vals.add(v.asInt());
        changed.add(f);
      } else if (ORG_BOOL.containsKey(f)) {
        sets.add(ORG_BOOL.get(f) + " = ?");
        vals.add(v.asBoolean());
        changed.add(f);
      }
    });
    if (sets.isEmpty()) throw Problem.bad("nothing_to_update", "No known fields");
    vals.add(o.org);
    ctx.json(db.tx(c -> {
      try {
        Db.update(c, "update organizations set " + String.join(", ", sets) + ", updated_at = now() where id = ?", vals.toArray());
      } catch (java.sql.SQLException e) {
        if ("23514".equals(e.getSQLState())) throw Problem.bad("out_of_range", "A value is out of range");
        throw e;
      }
      Audit.log(c, o.org, o.user.id(), o.user.label(), "org.settings_updated", o.org.toString(), Map.of("fields", changed), ip(ctx));
      return Db.one(c, "select * from organizations where id = ?", o.org);
    }));
  }

  /** ISO 13616 mod-97 check. */
  public static boolean validIban(String iban) {
    if (!iban.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}")) return false;
    String r = iban.substring(4) + iban.substring(0, 4);
    var sb = new StringBuilder();
    for (char ch : r.toCharArray()) sb.append(Character.isLetter(ch) ? String.valueOf(ch - 'A' + 10) : String.valueOf(ch));
    return new BigInteger(sb.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
  }

  private void changeRole(Context ctx) {
    var o = org(ctx, "members.manage");
    UUID target = UUID.fromString(ctx.pathParam("userId"));
    String role = field(ctx, "role");
    if (!Auth.ROLES.contains(role)) throw Problem.bad("invalid_role", "Unknown role");
    db.tx(c -> {
      var m = Db.one(c, "select role from memberships where org_id = ? and user_id = ? for update", o.org, target);
      if (m == null) throw Problem.notFound();
      if (("owner".equals(role) || "owner".equals(m.get("role"))) && !"owner".equals(o.role)) throw Problem.forbidden("owner");
      if ("owner".equals(m.get("role")) && !"owner".equals(role)) requireAnotherOwner(c, o.org, target);
      Db.update(c, "update memberships set role = ?, updated_at = now() where org_id = ? and user_id = ?", role, o.org, target);
      Db.update(c, "delete from sessions where user_id = ?", target); // privilege change: rotate sessions
      Audit.log(c, o.org, o.user.id(), o.user.label(), "member.role_changed", target.toString(), Map.of("from", m.get("role"), "to", role), ip(ctx));
      return null;
    });
    ctx.status(204);
  }

  private void removeMember(Context ctx) {
    var o = org(ctx, "members.manage");
    UUID target = UUID.fromString(ctx.pathParam("userId"));
    db.tx(c -> {
      var m = Db.one(c, "select role from memberships where org_id = ? and user_id = ? for update", o.org, target);
      if (m == null) throw Problem.notFound();
      if ("owner".equals(m.get("role"))) {
        if (!"owner".equals(o.role)) throw Problem.forbidden("owner");
        requireAnotherOwner(c, o.org, target);
      }
      Db.update(c, "delete from memberships where org_id = ? and user_id = ?", o.org, target);
      Audit.log(c, o.org, o.user.id(), o.user.label(), "member.removed", target.toString(), Map.of("role", m.get("role")), ip(ctx));
      return null;
    });
    ctx.status(204);
  }

  private static void requireAnotherOwner(Connection c, UUID org, UUID except) throws java.sql.SQLException {
    long owners = (long) Db.one(c, "select count(*) as n from memberships where org_id = ? and role = 'owner' and user_id <> ?", org, except).get("n");
    if (owners == 0) throw new Problem(409, "last_owner", "An organisation needs at least one owner");
  }

  private void invite(Context ctx) {
    var o = org(ctx, "members.manage");
    JsonNode b = json(ctx);
    String email = text(b, "email").toLowerCase(), role = text(b, "role");
    checkEmail(email);
    if (!Set.of("admin", "member", "viewer", "auditor").contains(role)) throw Problem.bad("invalid_role", "Unknown role");
    String token = Crypto.token();
    db.tx(c -> {
      Edition.require("members", edition.maxMembers(), membersAndInvites(c, o.org));
      Db.update(c, "insert into invitations (id, org_id, email, role, invited_by, expires_at) values (?,?,?,?,?, now() + interval '7 days')",
          Hashes.sha256(token), o.org, email, role, o.user.id());
      Audit.log(c, o.org, o.user.id(), o.user.label(), "member.invited", email, Map.of("role", role), ip(ctx));
      return null;
    });
    ctx.status(201).json(Map.of("link", cfg.baseUrl().replaceAll("/$", "") + "/invite/" + token));
  }

  // ---------- mailboxes ----------

  private void createMailbox(Context ctx) {
    var o = org(ctx, "settings.manage");
    requireMasterKey();
    JsonNode b = json(ctx);
    UUID id = Db.uuid7();
    db.tx(c -> {
      Edition.require("mailboxes", edition.maxMailboxes(), (long) Db.one(c, "select count(*) as n from mailboxes where org_id = ?", o.org).get("n"));
      Db.update(c, "insert into mailboxes (id, org_id, name, host, port, tls, username, password_enc, folder, processed_folder, poll_minutes) values (?,?,?,?,?,?,?,?,?,?,?)",
          id, o.org, text(b, "name"), text(b, "host"), b.path("port").asInt(993), b.path("tls").asBoolean(true), text(b, "username"),
          Crypto.encrypt(cfg.masterKey(), text(b, "password")), b.path("folder").asText("INBOX"), blankToNull(b.path("processedFolder").asText(null)),
          b.path("pollMinutes").asInt(5));
      Audit.log(c, o.org, o.user.id(), o.user.label(), "mailbox.created", id.toString(), Map.of("host", text(b, "host")), ip(ctx));
      return null;
    });
    ctx.status(201).json(Map.of("id", id));
  }

  private void updateMailbox(Context ctx) {
    var o = org(ctx, "settings.manage");
    JsonNode b = json(ctx);
    UUID id = id(ctx);
    db.tx(c -> {
      var mb = Db.one(c, "select id from mailboxes where id = ? and org_id = ? for update", id, o.org);
      if (mb == null) throw Problem.notFound();
      for (var f : List.of("name", "host", "username", "folder")) {
        if (b.hasNonNull(f)) Db.update(c, "update mailboxes set " + f + " = ? where id = ?", text(b, f), id);
      }
      if (b.has("processedFolder")) Db.update(c, "update mailboxes set processed_folder = ? where id = ?", blankToNull(b.path("processedFolder").asText(null)), id);
      if (b.hasNonNull("port")) Db.update(c, "update mailboxes set port = ? where id = ?", b.get("port").asInt(), id);
      if (b.hasNonNull("pollMinutes")) Db.update(c, "update mailboxes set poll_minutes = ? where id = ?", b.get("pollMinutes").asInt(), id);
      if (b.hasNonNull("tls")) Db.update(c, "update mailboxes set tls = ? where id = ?", b.get("tls").asBoolean(), id);
      if (b.hasNonNull("enabled")) Db.update(c, "update mailboxes set enabled = ? where id = ?", b.get("enabled").asBoolean(), id);
      if (b.hasNonNull("password") && !b.get("password").asText().isEmpty()) {
        requireMasterKey();
        Db.update(c, "update mailboxes set password_enc = ? where id = ?", Crypto.encrypt(cfg.masterKey(), b.get("password").asText()), id);
      }
      Db.update(c, "update mailboxes set updated_at = now() where id = ?", id);
      Audit.log(c, o.org, o.user.id(), o.user.label(), "mailbox.updated", id.toString(), Map.of(), ip(ctx));
      return null;
    });
    ctx.status(204);
  }

  // ---------- instance administration (operators only) ----------

  private Auth.User operator(Context ctx) {
    var u = user(ctx);
    if (!u.operator()) throw Problem.forbidden("operator");
    return u;
  }

  private void adminOverview(Context ctx) {
    operator(ctx);
    var m = new LinkedHashMap<String, Object>(db.one("select (select count(*) from users) as users, (select count(*) from organizations) as orgs, "
        + "(select count(*) from documents) as documents, (select coalesce(sum(size), 0) from documents) as bytes, "
        + "(select count(*) from (select distinct on (org_id) ok from integrity_checks order by org_id, created_at desc) c where not c.ok) as failing_checks, "
        + "(select count(*) from users where locked_until > now()) as locked_users"));
    m.put("version", Main.VERSION);
    m.put("edition", edition.name());
    m.put("validator", validator.engineName());
    m.put("masterKeySet", cfg.masterKey() != null);
    m.put("https", cfg.secureCookies());
    m.put("publicValidator", cfg.publicValidator());
    m.put("upgradeUrlSet", !cfg.upgradeUrl().isBlank());
    ctx.json(m);
  }

  private void adminUnlock(Context ctx) {
    var op = operator(ctx);
    UUID uid = uuid(ctx.pathParam("uid"));
    db.tx(c -> {
      if (Db.update(c, "update users set failed_logins = 0, locked_until = null, updated_at = now() where id = ?", uid) == 0) throw Problem.notFound();
      Audit.log(c, null, op.id(), op.label(), "admin.user_unlocked", uid.toString(), Map.of(), ip(ctx));
      return null;
    });
    ctx.status(204);
  }

  /** For users who lost their authenticator and recovery codes. Also signs the user out everywhere. */
  private void adminReset2fa(Context ctx) {
    var op = operator(ctx);
    UUID uid = uuid(ctx.pathParam("uid"));
    db.tx(c -> {
      if (Db.update(c, "update users set totp_enabled = false, totp_secret_enc = null, recovery_codes = '[]', totp_last_step = 0, updated_at = now() where id = ?", uid) == 0) throw Problem.notFound();
      Db.update(c, "delete from sessions where user_id = ?", uid);
      Audit.log(c, null, op.id(), op.label(), "admin.two_factor_reset", uid.toString(), Map.of(), ip(ctx));
      return null;
    });
    ctx.status(204);
  }

  private void adminOrgs(Context ctx) {
    operator(ctx);
    ctx.json(db.query("select o.id, o.name, o.created_at, (select count(*) from memberships where org_id = o.id) as members, "
        + "(select count(*) from invoices_outgoing where org_id = o.id and finalised_at >= date_trunc('month', now())) as invoices_this_month, "
        + "(select count(*) from mailboxes where org_id = o.id) as mailboxes, "
        + "(select count(*) from documents where org_id = o.id) as files, (select coalesce(sum(size), 0) from documents where org_id = o.id) as bytes, "
        + "(select ok from integrity_checks where org_id = o.id order by created_at desc limit 1) as last_check_ok, "
        + "(select created_at from integrity_checks where org_id = o.id order by created_at desc limit 1) as last_check_at "
        + "from organizations o order by o.created_at"));
  }

  private void adminMailGet(Context ctx) {
    operator(ctx);
    var row = new LinkedHashMap<>(db.one("select * from smtp_settings where id"));
    row.put("passwordSet", row.remove("passwordEnc") != null);
    ctx.json(row);
  }

  private void adminMailUpdate(Context ctx) {
    var op = operator(ctx);
    JsonNode b = json(ctx);
    db.tx(c -> {
      if (b.hasNonNull("host")) Db.update(c, "update smtp_settings set host = ? where id", text(b, "host"));
      if (b.hasNonNull("port")) Db.update(c, "update smtp_settings set port = ? where id", b.get("port").asInt());
      if (b.hasNonNull("encryption")) {
        String enc = text(b, "encryption");
        if (!Set.of("none", "starttls", "tls").contains(enc)) throw Problem.bad("invalid_encryption", "encryption must be none, starttls or tls");
        Db.update(c, "update smtp_settings set encryption = ? where id", enc);
      }
      if (b.has("username")) Db.update(c, "update smtp_settings set username = ? where id", blankToNull(b.path("username").asText(null)));
      if (b.has("fromName")) Db.update(c, "update smtp_settings set from_name = ? where id", blankToNull(b.path("fromName").asText(null)));
      if (b.hasNonNull("fromEmail")) Db.update(c, "update smtp_settings set from_email = ? where id", text(b, "fromEmail"));
      if (b.hasNonNull("password") && !b.get("password").asText().isEmpty()) {
        requireMasterKey();
        Db.update(c, "update smtp_settings set password_enc = ? where id", Crypto.encrypt(cfg.masterKey(), b.get("password").asText()));
      }
      if (b.hasNonNull("enabled")) {
        boolean wantEnabled = b.get("enabled").asBoolean();
        if (wantEnabled) {
          var cur = Db.one(c, "select host, from_email from smtp_settings where id");
          if (cur.get("host") == null || cur.get("fromEmail") == null) {
            throw Problem.bad("smtp_incomplete", "Set the server address and sender address before enabling mail sending");
          }
        }
        Db.update(c, "update smtp_settings set enabled = ? where id", wantEnabled);
      }
      Db.update(c, "update smtp_settings set updated_at = now() where id");
      Audit.log(c, null, op.id(), op.label(), "admin.mail_settings_updated", null, Map.of(), ip(ctx));
      return null;
    });
    ctx.status(204);
  }

  /**
   * Sends a short test message, to {@code to} in the body or the operator's own address, and records
   * the result. Any of host, port, encryption, username, fromEmail, fromName and password in the body
   * overrides the saved value for this one test, so an edited-but-not-yet-saved form can be tried first.
   */
  private void adminMailTest(Context ctx) {
    var op = operator(ctx);
    requireMasterKey();
    JsonNode b = ctx.body().isBlank() ? Json.MAPPER.createObjectNode() : json(ctx); // body is optional: no fields are required
    String to = b.path("to").asText("").isBlank() ? op.email() : text(b, "to");
    var settings = new java.util.HashMap<>(db.one("select * from smtp_settings where id"));
    for (String f : List.of("host", "username", "fromEmail", "fromName", "encryption")) {
      if (b.hasNonNull(f)) settings.put(f, b.path(f).asText());
    }
    if (b.hasNonNull("port")) settings.put("port", b.get("port").asInt());
    if (b.hasNonNull("password") && !b.get("password").asText().isBlank()) settings.put("password", b.get("password").asText());
    String error = null;
    try {
      mailer.send(settings, to, null, "Belegwerk: Testnachricht / test message",
          "Diese Nachricht bestätigt, dass Belegwerk E-Mails über diesen Server versenden kann.\n\n"
              + "This message confirms that Belegwerk can send email through this server.", null);
    } catch (Exception e) {
      error = e.getClass().getSimpleName() + ": " + e.getMessage();
    }
    db.update("update smtp_settings set last_test_at = now(), last_test_ok = ?, last_test_error = ? where id", error == null, error);
    ctx.json(Map.of("ok", error == null, "error", error == null ? "" : error));
  }

  private static UUID uuid(String s) {
    try { return UUID.fromString(s); } catch (IllegalArgumentException e) { throw Problem.notFound(); }
  }

  private static long membersAndInvites(Connection c, UUID org) throws java.sql.SQLException {
    return (long) Db.one(c, "select (select count(*) from memberships where org_id = ?) + (select count(*) from invitations where org_id = ? "
        + "and accepted_at is null and expires_at > now()) as n", org, org).get("n");
  }

  private void editionInfo(Context ctx) {
    var o = org(ctx, "read");
    var u = db.one("select (select count(*) from memberships where org_id = ?) as members, "
        + "(select count(*) from invoices_outgoing where org_id = ? and finalised_at >= date_trunc('month', now())) as invoices, "
        + "(select count(*) from mailboxes where org_id = ?) as mailboxes", o.org, o.org, o.org);
    var limits = new LinkedHashMap<String, Object>();
    limits.put("members", Map.of("used", u.get("members"), "max", edition.maxMembers() == null ? "" : edition.maxMembers()));
    limits.put("invoicesPerMonth", Map.of("used", u.get("invoices"), "max", edition.maxInvoicesPerMonth() == null ? "" : edition.maxInvoicesPerMonth()));
    limits.put("mailboxes", Map.of("used", u.get("mailboxes"), "max", edition.maxMailboxes() == null ? "" : edition.maxMailboxes()));
    ctx.json(Map.of("name", edition.name(), "limits", limits));
  }

  private void requireMasterKey() {
    if (cfg.masterKey() == null) throw new Problem(503, "master_key_missing", "BELEGWERK_MASTER_KEY is not set; mailbox passwords cannot be stored");
  }

  // ---------- validation ----------

  private void validate(Context ctx) {
    var o = org(ctx, "validate");
    boolean strict = (Boolean) db.one("select warnings_as_errors from organizations where id = ?", o.org).get("warningsAsErrors");
    var out = new ArrayList<Map<String, Object>>();
    for (var f : uploads(ctx)) {
      for (var part : Inbox.expand(f, cfg.maxUploadBytes())) {
        if (part.bytes() == null) {
          out.add(Map.of("fileName", part.name(), "skipped", true));
          continue;
        }
        Report r = validator.validate(part.name(), part.bytes(), strict);
        UUID id = db.tx(c -> Outgoing.saveReport(c, o.org, "validator", r, o.user.id()));
        out.add(Map.of("id", id, "report", r));
      }
    }
    ctx.json(out);
  }

  private void publicValidate(Context ctx) {
    if (!cfg.publicValidator()) throw Problem.notFound();
    if (!publicLimit.allow("pv:" + ip(ctx))) throw new Problem(429, "rate_limited", "Too many validations from your address; try again in an hour");
    var files = uploads(ctx);
    if (files.size() != 1) throw Problem.bad("one_file", "Upload exactly one XML or PDF file");
    var f = files.getFirst();
    ctx.json(validator.validate(f.name(), f.bytes(), false)); // processed in memory only, nothing stored or logged
  }

  private void reports(Context ctx) {
    var o = org(ctx, "read");
    String q = ctx.queryParam("q"), verdict = ctx.queryParam("verdict");
    ctx.json(db.query("select id, source, file_name, verdict, syntax, profile, errors, warnings, created_at from validation_reports where org_id = ? "
            + "and (?::text is null or verdict = ?) and (?::text is null or file_name ilike ?) order by created_at desc limit 200",
        o.org, verdict, verdict, q, q == null ? null : "%" + q + "%"));
  }

  // ---------- lists ----------

  private void invoices(Context ctx) {
    var o = org(ctx, "read");
    String status = ctx.queryParam("status"), q = like(ctx.queryParam("q"));
    ctx.json(db.query("select id, status, type_code, number, buyer_name, issue_date, net, vat, gross, currency, related_invoice_id, finalised_at, created_at, updated_at "
            + "from invoices_outgoing where org_id = ? and (?::text is null or status = ?) "
            + "and (?::text is null or coalesce(number, '') ilike ? or coalesce(buyer_name, '') ilike ?) order by coalesce(finalised_at, created_at) desc limit 500",
        o.org, status, status, q, q, q));
  }

  private void inboxList(Context ctx) {
    var o = org(ctx, "read");
    String status = ctx.queryParam("status"), q = like(ctx.queryParam("q"));
    ctx.json(db.query("select i.id, i.status, i.verdict, i.source, i.file_name, i.number, i.issue_date, i.seller_name, i.gross, i.currency, "
            + "i.duplicate_of, i.created_at, m.name as mailbox from invoices_incoming i left join mailboxes m on m.id = i.mailbox_id "
            + "where i.org_id = ? and (?::text is null or i.status = ?) "
            + "and (?::text is null or (coalesce(i.number, '') || ' ' || coalesce(i.seller_name, '') || ' ' || i.file_name) ilike ?) "
            + "order by i.created_at desc limit 500", o.org, status, status, q, q));
  }

  private void inboxUpload(Context ctx) {
    var o = org(ctx, "inbox.write");
    var out = new ArrayList<Inbox.Ingested>();
    for (var f : uploads(ctx)) out.addAll(inbox.ingest(o.org, "upload", null, f, o.user, o.user.label()));
    ctx.status(201).json(out);
  }

  private void documents(Context ctx) {
    var o = org(ctx, "read");
    String q = like(ctx.queryParam("q")), direction = ctx.queryParam("direction");
    ctx.json(db.query("select * from (select d.id, d.sha256, d.size, d.media_type, d.file_name, d.created_at, d.retain_until, d.created_by, "
            + "coalesce(i.number, ou.number) as number, coalesce(i.seller_name, ou.buyer_name) as counterparty, coalesce(i.gross, ou.gross) as gross, "
            + "case when i.id is not null then 'incoming' when ou.id is not null then 'outgoing' else 'other' end as direction "
            + "from documents d left join invoices_incoming i on i.document_id = d.id "
            + "left join invoices_outgoing ou on (ou.xml_document_id = d.id or ou.pdf_document_id = d.id) where d.org_id = ?) x "
            + "where (?::text is null or direction = ?) "
            + "and (?::text is null or (file_name || ' ' || coalesce(number, '') || ' ' || coalesce(counterparty, '') || ' ' || sha256) ilike ?) "
            + "order by created_at desc limit 500", o.org, direction, direction, q, q));
  }

  private Map<String, Object> document(Context ctx, String perm) {
    var o = org(ctx, perm);
    return found(db.one("select * from documents where id = ? and org_id = ?", id(ctx), o.org));
  }

  private Map<String, Object> withReport(Connection c, Map<String, Object> row) throws java.sql.SQLException {
    var m = new LinkedHashMap<>(row);
    if (row.get("reportId") != null) m.put("report", Db.one(c, "select * from validation_reports where id = ?", row.get("reportId")));
    return m;
  }

  // ---------- dashboard ----------

  private void dashboard(Context ctx) {
    var o = org(ctx, "read");
    int days = Math.max(1, Math.min(365, ctx.queryParam("days") == null ? 30 : Integer.parseInt(ctx.queryParam("days"))));
    UUID org = o.org;
    ctx.json(db.tx(c -> {
      var m = new LinkedHashMap<String, Object>();
      m.put("days", days);
      m.put("kpis", Db.one(c, """
          select
            (select count(*) from invoices_outgoing where org_id = ? and finalised_at >= now() - make_interval(days => ?)) as issued,
            (select count(*) from invoices_outgoing where org_id = ? and finalised_at >= now() - make_interval(days => ? * 2) and finalised_at < now() - make_interval(days => ?)) as issued_prev,
            (select count(*) from invoices_incoming where org_id = ? and created_at >= now() - make_interval(days => ?)) as received,
            (select count(*) from invoices_incoming where org_id = ? and created_at >= now() - make_interval(days => ? * 2) and created_at < now() - make_interval(days => ?)) as received_prev,
            (select count(*) filter (where verdict <> 'valid') from validation_reports where org_id = ? and created_at >= now() - make_interval(days => ?)) as failed,
            (select count(*) from validation_reports where org_id = ? and created_at >= now() - make_interval(days => ?)) as validated,
            (select count(*) filter (where verdict <> 'valid') from validation_reports where org_id = ? and created_at >= now() - make_interval(days => ? * 2) and created_at < now() - make_interval(days => ?)) as failed_prev,
            (select count(*) from validation_reports where org_id = ? and created_at >= now() - make_interval(days => ? * 2) and created_at < now() - make_interval(days => ?)) as validated_prev,
            (select count(*) from documents where org_id = ?) as archived,
            (select count(*) from documents where org_id = ? and created_at < now() - make_interval(days => ?)) as archived_prev
          """, org, days, org, days, days, org, days, org, days, days, org, days, org, days, org, days, days, org, days, days, org, org, days));
      m.put("activity", Db.query(c, """
          select d::date as day,
            (select count(*) from invoices_outgoing x where x.org_id = ? and x.finalised_at >= d and x.finalised_at < d + interval '1 day') as issued,
            (select count(*) from invoices_incoming x where x.org_id = ? and x.created_at >= d and x.created_at < d + interval '1 day') as received,
            (select count(*) from documents x where x.org_id = ? and x.created_at >= d and x.created_at < d + interval '1 day') as archived
          from generate_series(current_date - (? - 1), current_date, interval '1 day') d order by d
          """, org, org, org, days));
      m.put("topRules", Db.query(c, """
          select i->>'ruleId' as rule_id, min(i->>'message') as message, count(*) as n
          from validation_reports r, jsonb_array_elements(r.issues) i
          where r.org_id = ? and r.created_at >= now() - make_interval(days => ?) and i->>'severity' = 'error'
          group by 1 order by n desc, 1 limit 5
          """, org, days));
      m.put("review", Db.query(c, "select id, status, file_name, number, seller_name, gross, currency, created_at from invoices_incoming "
          + "where org_id = ? and status in ('valid', 'in_review') order by created_at limit 5", org));
      m.put("reviewCount", Db.one(c, "select count(*) as n from invoices_incoming where org_id = ? and status in ('valid', 'in_review')", org).get("n"));
      m.put("drafts", Db.query(c, "select id, type_code, buyer_name, updated_at from invoices_outgoing where org_id = ? and status = 'draft' order by updated_at desc limit 5", org));
      m.put("recent", Db.query(c, """
          (select 'incoming' as kind, id, coalesce(number, file_name) as label, seller_name as counterparty, status, verdict, gross, currency, created_at as at
             from invoices_incoming where org_id = ? order by created_at desc limit 10)
          union all
          (select 'outgoing', id, number, buyer_name, status, 'valid', gross, currency, finalised_at
             from invoices_outgoing where org_id = ? and finalised_at is not null order by finalised_at desc limit 10)
          order by at desc limit 10
          """, org, org));
      var status = new LinkedHashMap<String, Object>();
      status.put("validator", validator.engineName());
      status.put("mailboxes", Db.one(c, "select count(*) as total, count(*) filter (where last_error is not null) as failing, max(last_poll_at) as last_poll "
          + "from mailboxes where org_id = ? and enabled", org));
      status.put("integrity", Db.one(c, "select ok, checked, created_at from integrity_checks where org_id = ? order by created_at desc limit 1", org));
      status.put("storage", Db.one(c, "select count(*) as files, coalesce(sum(size), 0) as bytes from documents where org_id = ?", org));
      m.put("system", status);
      return m;
    }));
  }

  // ---------- archive ----------

  public Map<String, Object> integrityCheck(UUID org, String actor) {
    return db.tx(c -> {
      var v = archive.verify(c, org);
      UUID id = Db.uuid7();
      Db.update(c, "insert into integrity_checks (id, org_id, ok, checked, problems) values (?,?,?,?,?)", id, org, v.ok(), v.checked(), Db.jsonb(v.problems()));
      Audit.log(c, org, null, actor, v.ok() ? "archive.integrity_ok" : "archive.integrity_failed", id.toString(),
          Map.of("checked", v.checked(), "problems", v.problems().size()), null);
      if (!v.ok()) log.error("archive integrity check failed for org {}: {}", org, v.problems());
      return Db.one(c, "select * from integrity_checks where id = ?", id);
    });
  }

  private void auditExport(Context ctx) throws Exception {
    var o = org(ctx, "archive.export");
    String name = "belegwerk-audit-export-" + java.time.LocalDate.now() + ".zip";
    db.tx(c -> {
      Audit.log(c, o.org, o.user.id(), o.user.label(), "archive.exported", null, Map.of(), ip(ctx));
      return null;
    });
    ctx.contentType("application/zip").header("Content-Disposition", "attachment; filename=\"" + name + "\"");
    var buf = new java.io.ByteArrayOutputStream();
    // shortcut: built in memory; stream to the response once exports exceed a few hundred MB
    db.tx(c -> {
      AuditExport.write(c, archive, signing, o.org, Main.VERSION, buf);
      return null;
    });
    ctx.result(buf.toByteArray());
  }

  /** The XML inside an archived file (the file itself, or the XML embedded in a ZUGFeRD PDF). */
  static byte[] invoiceXml(byte[] file) {
    byte[] xml = rawInvoiceXml(file);
    try {
      Detect.parse(xml); // rejects DOCTYPE, so no later renderer resolves external entities
    } catch (Detect.Rejected e) {
      throw new Problem(422, "not_einvoice", "The invoice XML cannot be displayed: " + e.getMessage());
    }
    return xml;
  }

  private static byte[] rawInvoiceXml(byte[] file) {
    if (!Detect.isPdf(file)) return file;
    byte[] xml;
    try {
      xml = new ZUGFeRDImporter(new ByteArrayInputStream(file)).getRawXML();
    } catch (RuntimeException e) {
      xml = null;
    }
    if (xml == null || xml.length == 0) throw new Problem(422, "not_einvoice", "This PDF contains no invoice XML");
    return xml;
  }

  // ---------- helpers ----------

  private void securityHeaders(Context ctx) {
    ctx.header("X-Content-Type-Options", "nosniff");
    ctx.header("Referrer-Policy", "same-origin");
    ctx.header("X-Frame-Options", "DENY");
    ctx.header("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; "
        + "frame-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'; object-src 'none'");
    if (cfg.secureCookies()) ctx.header("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
    if (ctx.path().startsWith("/api/")) ctx.header("Cache-Control", "no-store");
    String m = ctx.method().name();
    if (ctx.path().startsWith("/api/v1/") && !m.equals("GET") && !m.equals("HEAD") && !"1".equals(ctx.header(CSRF_HEADER))) {
      throw new Problem(403, "csrf", "Missing " + CSRF_HEADER + " header");
    }
  }

  private static void problem(Context ctx, int status, String code, String detail, Map<String, ?> extra) {
    var body = new LinkedHashMap<String, Object>();
    body.put("type", "about:blank");
    body.put("title", code);
    body.put("status", status);
    body.put("code", code);
    body.put("detail", detail);
    body.putAll(extra);
    ctx.status(status).contentType("application/problem+json").result(toJson(body));
  }

  private static String toJson(Object o) {
    try { return Json.MAPPER.writeValueAsString(o); } catch (Exception e) { return "{}"; }
  }

  Auth.User user(Context ctx) {
    var u = Auth.userForToken(db, ctx.cookie(COOKIE));
    if (u == null) throw new Problem(401, "unauthenticated", "Please sign in");
    return u;
  }

  OrgCtx org(Context ctx, String permission) {
    var u = user(ctx);
    UUID org;
    try {
      org = UUID.fromString(ctx.pathParam("org"));
    } catch (IllegalArgumentException e) {
      throw Problem.notFound();
    }
    var m = db.one("select role from memberships where org_id = ? and user_id = ?", org, u.id());
    if (m == null) throw Problem.notFound();
    String role = (String) m.get("role");
    if (!Auth.can(role, permission)) throw Problem.forbidden(permission);
    return new OrgCtx(org, role, u);
  }

  private void setCookie(Context ctx, String token) {
    ctx.header("Set-Cookie", COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" + Auth.SESSION_TTL.toSeconds()
        + (cfg.secureCookies() ? "; Secure" : ""));
  }

  private List<Inbox.InFile> uploads(Context ctx) {
    var out = new ArrayList<Inbox.InFile>();
    for (UploadedFile f : ctx.uploadedFiles()) {
      if (f.size() > cfg.maxUploadBytes()) throw new Problem(413, "too_large", f.filename() + " exceeds " + cfg.maxUploadMb() + " MB");
      try (InputStream in = f.content()) {
        out.add(new Inbox.InFile(f.filename() == null ? "upload" : f.filename(), in.readAllBytes()));
      } catch (IOException e) {
        throw Problem.bad("upload_failed", e.getMessage());
      }
    }
    if (out.isEmpty()) throw Problem.bad("no_file", "No file uploaded");
    return out;
  }

  private static void sendFile(Context ctx, byte[] data, String type, String name) {
    ctx.contentType(type).header("Content-Disposition", "attachment; filename=\"" + name.replaceAll("[^A-Za-z0-9._-]", "_") + "\"").result(data);
  }

  private String ip(Context ctx) {
    String fwd = cfg.trustProxy() ? ctx.header("X-Forwarded-For") : null;
    // The proxy appends the address it saw last; earlier entries are client-controlled.
    if (fwd == null || fwd.isBlank()) return ctx.ip();
    String[] parts = fwd.split(",");
    return parts[parts.length - 1].strip();
  }

  private static String lang(Context ctx) { return "en".equals(ctx.queryParam("lang")) ? "en" : "de"; }

  private static UUID id(Context ctx) {
    try {
      return UUID.fromString(ctx.pathParam("id"));
    } catch (IllegalArgumentException e) {
      throw Problem.notFound();
    }
  }

  private static <T> T found(T v) {
    if (v == null) throw Problem.notFound();
    return v;
  }

  private static <T> T body(Context ctx, Class<T> type) {
    try {
      return Json.MAPPER.readValue(ctx.body(), type);
    } catch (Exception e) {
      throw Problem.bad("invalid_json", "Request body is not valid: " + e.getMessage());
    }
  }

  private static JsonNode json(Context ctx) { return body(ctx, JsonNode.class); }

  private static String field(Context ctx, String name) { return text(json(ctx), name); }

  private static String text(JsonNode b, String f) {
    String v = b.path(f).asText("").strip();
    if (v.isEmpty()) throw Problem.bad("required", f + " is required");
    if (v.length() > 500) throw Problem.bad("too_long", f + " is too long");
    return v;
  }

  private static void checkPassword(String pw) {
    if (pw == null || pw.length() < 12) throw Problem.bad("weak_password", "Password must have at least 12 characters");
    if (pw.length() > 200) throw Problem.bad("too_long", "Password is too long");
  }

  private static void checkEmail(String e) {
    if (!e.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw Problem.bad("invalid_email", "Email address is not valid");
  }

  private static String like(String q) { return q == null || q.isBlank() ? null : "%" + q.strip() + "%"; }

  private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.strip(); }

  private static String baseName(String n) { int i = n.lastIndexOf('.'); return i > 0 ? n.substring(0, i) : n; }

  private static InvoiceData sample() {
    try (var in = Api.class.getResourceAsStream("/sample-invoice.json")) {
      return Json.MAPPER.readValue(in, InvoiceData.class);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
