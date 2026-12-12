// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.inbox;

import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetupTest;
import dev.pixelcity.belegwerk.TestDb;
import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.auth.Crypto;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.engine.TestEnv;
import dev.pixelcity.belegwerk.web.Problem;
import jakarta.activation.DataHandler;
import jakarta.mail.Message;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class InboxTest {
  @RegisterExtension
  static GreenMailExtension mail = new GreenMailExtension(ServerSetupTest.SMTP_IMAP);

  @TempDir Path dir;

  @Test
  void mailboxDeliversValidatedArchivedInvoices() throws Exception {
    var db = TestDb.db();
    UUID org = TestDb.newOrg();
    byte[] key = Crypto.token().substring(0, 32).getBytes();
    var archive = new Archive(dir);
    var inbox = new Inbox(db, archive, TestEnv.validator(), 10 * 1024 * 1024);
    var poller = new MailPoller(db, inbox, key, 10 * 1024 * 1024);

    mail.setUser("rechnungen@beispiel.invalid", "rechnungen", "geheim-im-test");
    byte[] xml = Files.readAllBytes(Path.of(System.getProperty("kosit.suite.dir"), "instances/standard/01.02a-INVOICE_uncefact.xml"));
    var msg = new MimeMessage(GreenMailUtil.getSession(ServerSetupTest.SMTP));
    msg.setFrom(new InternetAddress("lieferant@beispiel.invalid"));
    msg.setRecipient(Message.RecipientType.TO, new InternetAddress("rechnungen@beispiel.invalid"));
    msg.setSubject("Rechnung");
    var body = new MimeBodyPart();
    body.setText("Anbei die Rechnung.");
    var att = new MimeBodyPart();
    att.setDataHandler(new DataHandler(new ByteArrayDataSource(xml, "application/xml")));
    att.setFileName("rechnung.xml");
    msg.setContent(new MimeMultipart(body, att));
    GreenMailUtil.sendMimeMessage(msg);

    UUID mb = Db.uuid7();
    db.update("insert into mailboxes (id, org_id, name, host, port, tls, username, password_enc, processed_folder) values (?,?,?,?,?,?,?,?,?)",
        mb, org, "Rechnungen", "127.0.0.1", ServerSetupTest.IMAP.getPort(), false, "rechnungen", Crypto.encrypt(key, "geheim-im-test"), "Verarbeitet");

    assertEquals(1, poller.poll(mb));
    var item = db.one("select status, verdict, source, number from invoices_incoming where org_id = ?", org);
    assertEquals("valid", item.get("status"));
    assertEquals("mail", item.get("source"));
    assertNotNull(item.get("number"));
    assertNull(db.one("select last_error from mailboxes where id = ?", mb).get("lastError"));
    assertEquals(0, poller.poll(mb), "processed messages are not ingested twice");
    assertTrue(db.tx(c -> archive.verify(c, org)).ok());
  }

  @Test
  void wrongPasswordIsRecordedOnTheMailbox() {
    var db = TestDb.db();
    UUID org = TestDb.newOrg();
    byte[] key = Crypto.token().substring(0, 32).getBytes();
    mail.setUser("x@beispiel.invalid", "x", "right-password");
    var poller = new MailPoller(db, new Inbox(db, new Archive(dir), TestEnv.validator(), 1024), key, 1024);
    UUID mb = Db.uuid7();
    db.update("insert into mailboxes (id, org_id, name, host, port, tls, username, password_enc) values (?,?,?,?,?,?,?,?)",
        mb, org, "X", "127.0.0.1", ServerSetupTest.IMAP.getPort(), false, "x", Crypto.encrypt(key, "wrong"));
    assertEquals(0, poller.poll(mb));
    assertNotNull(db.one("select last_error from mailboxes where id = ?", mb).get("lastError"));
  }

  @Test
  void zipBombIsRejectedWithoutInflating() throws Exception {
    var buf = new ByteArrayOutputStream();
    try (var z = new ZipOutputStream(buf)) {
      z.putNextEntry(new ZipEntry("../../etc/bomb.txt"));
      byte[] zeros = new byte[1024 * 1024];
      for (int i = 0; i < 64; i++) z.write(zeros); // 64 MB of zeros, a few KB compressed
      z.closeEntry();
    }
    long t = System.nanoTime();
    var e = assertThrows(Problem.class, () -> Inbox.expand(new Inbox.InFile("x.zip", buf.toByteArray()), 1024 * 1024));
    assertEquals("zip_entry_too_large", e.code);
    assertTrue(System.nanoTime() - t < 2_000_000_000L);
  }

  @Test
  void zipEntryNamesNeverBecomePaths() throws Exception {
    var buf = new ByteArrayOutputStream();
    try (var z = new ZipOutputStream(buf)) {
      z.putNextEntry(new ZipEntry("../../../tmp/evil.xml"));
      z.write("<x/>".getBytes());
      z.closeEntry();
      z.putNextEntry(new ZipEntry("notes.txt"));
      z.write("hi".getBytes());
      z.closeEntry();
    }
    var files = Inbox.expand(new Inbox.InFile("x.zip", buf.toByteArray()), 1024);
    assertEquals("evil.xml", files.get(0).name());
    assertNull(files.get(1).bytes(), "unsupported entries are reported, not processed");
  }
}
