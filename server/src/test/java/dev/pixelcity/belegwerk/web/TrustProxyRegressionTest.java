// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.web;

import dev.pixelcity.belegwerk.Config;
import dev.pixelcity.belegwerk.TestDb;
import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.auth.Crypto;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.edition.Edition;
import dev.pixelcity.belegwerk.engine.TestEnv;
import dev.pixelcity.belegwerk.inbox.Inbox;
import dev.pixelcity.belegwerk.inbox.MailPoller;
import dev.pixelcity.belegwerk.invoices.Outgoing;
import dev.pixelcity.belegwerk.mail.Mailer;
import io.javalin.Javalin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Behind a reverse proxy (BELEGWERK_TRUST_PROXY=true) the client IP must come from the address the proxy
 * appended last, not from the first entry, which the client controls.
 */
class TrustProxyRegressionTest {
  static Javalin app;
  static String base;
  static final String EMAIL = "xff-" + UUID.randomUUID() + "@beispiel.invalid";

  @BeforeAll
  static void start() throws Exception {
    var db = TestDb.db();
    byte[] key = Crypto.token().substring(0, 32).getBytes(StandardCharsets.US_ASCII);
    Path data = Files.createTempDirectory("bw-xff");
    var cfg = new Config("", "", "", data, Path.of(System.getProperty("kosit.config.dir")), data.resolve("web"), 0,
        "http://localhost", true, 10, true, "", "", key);
    var validator = TestEnv.validator();
    var archive = new Archive(data.resolve("archive"));
    var inbox = new Inbox(db, archive, validator, cfg.maxUploadBytes());
    var edition = new Edition("test", null, null, null, null);
    var mailer = new Mailer(key);
    var api = new Api(cfg, db, archive, validator, new Outgoing(db, archive, validator, edition, mailer), inbox,
        new MailPoller(db, inbox, key, cfg.maxUploadBytes()), Crypto.signingKey(data.resolve("keys")), edition, mailer);
    app = api.create().start(0);
    base = "http://localhost:" + app.port();
    db.update("insert into users (id, email, name, password_hash, language) values (?,?,?,?, 'de')",
        Db.uuid7(), EMAIL, "Forwarded", Crypto.hashPassword("korrekt-pferd-batterie-1"));
  }

  @AfterAll
  static void stop() {
    if (app != null) app.stop();
  }

  @Test
  void loginRateLimitCannotBeBypassedWithSpoofedForwardedFor() throws Exception {
    var http = HttpClient.newHttpClient();
    int limited = 0;
    for (int i = 0; i < 25; i++) {
      // The client sends a fake first address; the proxy appends the real one (203.0.113.7) last.
      var req = HttpRequest.newBuilder(URI.create(base + "/api/v1/auth/login"))
          .header("Content-Type", "application/json")
          .header("X-Belegwerk-Request", "1")
          .header("X-Forwarded-For", "198.51.100." + i + ", 203.0.113.7")
          .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"" + EMAIL + "\",\"password\":\"falsch-" + i + "\"}"))
          .build();
      if (http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode() == 429) limited++;
    }
    assertTrue(limited > 0, "no request was rate limited: the client-supplied forwarded address decides the limit");
  }
}
