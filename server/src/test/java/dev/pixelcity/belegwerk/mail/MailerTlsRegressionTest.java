// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.mail;

import jakarta.mail.Session;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MailerTlsRegressionTest {

  /** With STARTTLS, TLS is mandatory and the server certificate must match the host name. */
  @Test
  void starttlsIsRequiredAndCertificateIsChecked() throws Exception {
    Method session = Mailer.class.getDeclaredMethod("session", Map.class);
    session.setAccessible(true);
    Map<String, Object> settings = Map.of("host", "smtp.example.invalid", "port", 587,
        "encryption", "starttls", "username", "user");
    Session s = (Session) session.invoke(new Mailer(null), settings);
    assertEquals("true", s.getProperty("mail.smtp.starttls.required"), "STARTTLS is optional");
    assertEquals("true", s.getProperty("mail.smtp.ssl.checkserveridentity"), "certificate host name is not checked");
  }
}
