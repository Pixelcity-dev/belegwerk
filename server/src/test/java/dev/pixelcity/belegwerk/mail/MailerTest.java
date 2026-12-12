// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.mail;

import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import dev.pixelcity.belegwerk.auth.Crypto;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MailerTest {
  @RegisterExtension
  static GreenMailExtension smtp = new GreenMailExtension(ServerSetupTest.SMTP);

  static Map<String, Object> settings(int port) {
    var m = new HashMap<String, Object>();
    m.put("host", "127.0.0.1");
    m.put("port", port);
    m.put("encryption", "none");
    m.put("fromEmail", "rechnung@beispiel.invalid");
    m.put("fromName", "Beispiel Software GmbH");
    return m;
  }

  @Test
  void sendsWithAttachmentAndNoAuthRequired() throws Exception {
    var mailer = new Mailer(null); // no username configured, so the master key is never touched
    mailer.send(settings(smtp.getSmtp().getPort()), "einkauf@kunde.invalid", "Kunde Handels AG", "Ihre Rechnung RE-2026-0001",
        "Anbei die Rechnung.", new Mailer.Attachment("RE-2026-0001.pdf", "application/pdf", "%PDF-1.4 test".getBytes(StandardCharsets.UTF_8)));
    assertEquals(1, smtp.getReceivedMessages().length);
    var msg = smtp.getReceivedMessages()[0];
    assertEquals("Ihre Rechnung RE-2026-0001", msg.getSubject());
    assertEquals("einkauf@kunde.invalid", ((jakarta.mail.internet.InternetAddress) msg.getAllRecipients()[0]).getAddress());
    assertTrue(msg.getContentType().startsWith("multipart/"), msg.getContentType());
  }

  @Test
  void sendsPlainTextWithoutAttachment() throws Exception {
    new Mailer(null).send(settings(smtp.getSmtp().getPort()), "jemand@beispiel.invalid", null, "Testnachricht", "Hallo Welt", null);
    assertEquals(1, smtp.getReceivedMessages().length);
    assertEquals("Hallo Welt", smtp.getReceivedMessages()[0].getContent());
  }

  @Test
  void decryptsAStoredPasswordWhenNoneIsGivenDirectly() throws Exception {
    byte[] key = Crypto.token().substring(0, 32).getBytes(StandardCharsets.US_ASCII);
    smtp.setUser("relay@beispiel.invalid", "relay", "geheim-im-test");
    var s = settings(smtp.getSmtp().getPort());
    s.put("username", "relay"); // GreenMail authenticates against the login name, not the email address
    s.put("passwordEnc", Crypto.encrypt(key, "geheim-im-test"));
    new Mailer(key).send(s, "jemand@beispiel.invalid", null, "Mit Zugangsdaten", "Hallo", null);
    assertEquals(1, smtp.getReceivedMessages().length);
  }

  @Test
  void anUnsavedPasswordOverridesTheStoredOne() throws Exception {
    smtp.setUser("relay2@beispiel.invalid", "relay2", "richtiges-passwort");
    var s = settings(smtp.getSmtp().getPort());
    s.put("username", "relay2");
    s.put("password", "richtiges-passwort"); // a not-yet-saved password, as the admin "test" action sends it
    s.put("passwordEnc", Crypto.encrypt(new byte[32], "falsches-passwort"));
    new Mailer(new byte[32]).send(s, "jemand@beispiel.invalid", null, "Mit ungespeichertem Passwort", "Hallo", null);
    assertEquals(1, smtp.getReceivedMessages().length);
  }

  @Test
  void failsWithAClearErrorWhenNothingIsListening() {
    var mailer = new Mailer(null);
    assertThrows(MessagingException.class, () -> mailer.send(settings(1), "jemand@beispiel.invalid", null, "x", "x", null));
  }
}
