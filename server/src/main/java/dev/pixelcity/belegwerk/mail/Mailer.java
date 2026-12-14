// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.mail;

import dev.pixelcity.belegwerk.auth.Crypto;
import jakarta.activation.DataHandler;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;

import java.io.UnsupportedEncodingException;
import java.util.Map;
import java.util.Properties;

/**
 * Sends mail (test messages, invoices) through the single instance-wide SMTP server configured by
 * operators under Verwaltung. The counterpart of {@link dev.pixelcity.belegwerk.inbox.MailPoller},
 * which receives; this one sends.
 */
public final class Mailer {
  private final byte[] masterKey;

  public Mailer(byte[] masterKey) { this.masterKey = masterKey; }

  public record Attachment(String fileName, String mediaType, byte[] bytes) {}

  /**
   * Sends a plain-text message with an optional single attachment. {@code settings} is a row of
   * {@code smtp_settings}; a {@code "password"} entry overrides the stored, encrypted one, so a not-yet-saved
   * password can be test-sent before it is persisted. Throws with the server's own message on failure.
   */
  public void send(Map<String, Object> settings, String toEmail, String toName, String subject, String text, Attachment attachment) throws MessagingException {
    Session session = session(settings);
    var msg = new MimeMessage(session);
    msg.setFrom(address((String) settings.get("fromEmail"), (String) settings.get("fromName")));
    msg.setRecipient(Message.RecipientType.TO, address(toEmail, toName));
    msg.setSubject(subject, "UTF-8");
    if (attachment == null) {
      msg.setText(text, "UTF-8");
    } else {
      var body = new MimeBodyPart();
      body.setText(text, "UTF-8");
      var file = new MimeBodyPart();
      file.setDataHandler(new DataHandler(new ByteArrayDataSource(attachment.bytes(), attachment.mediaType())));
      file.setFileName(attachment.fileName());
      var mp = new MimeMultipart();
      mp.addBodyPart(body);
      mp.addBodyPart(file);
      msg.setContent(mp);
    }
    String username = (String) settings.get("username");
    if (username == null || username.isBlank()) {
      Transport.send(msg);
    } else {
      Transport.send(msg, msg.getAllRecipients(), username, password(settings));
    }
  }

  private Session session(Map<String, Object> settings) {
    String enc = (String) settings.get("encryption");
    var p = new Properties();
    p.put("mail.smtp.host", String.valueOf(settings.get("host")));
    p.put("mail.smtp.port", String.valueOf(settings.get("port")));
    String username = (String) settings.get("username");
    p.put("mail.smtp.auth", String.valueOf(username != null && !username.isBlank()));
    p.put("mail.smtp.connectiontimeout", "15000");
    p.put("mail.smtp.timeout", "20000");
    p.put("mail.smtp.writetimeout", "20000");
    if ("starttls".equals(enc)) {
      p.put("mail.smtp.starttls.enable", "true");
      p.put("mail.smtp.starttls.required", "true");
    }
    if ("tls".equals(enc)) p.put("mail.smtp.ssl.enable", "true");
    if ("starttls".equals(enc) || "tls".equals(enc)) p.put("mail.smtp.ssl.checkserveridentity", "true");
    return Session.getInstance(p);
  }

  /** A not-yet-saved password (under test) wins over the stored, encrypted one. */
  private String password(Map<String, Object> settings) {
    Object raw = settings.get("password");
    if (raw != null) return (String) raw;
    byte[] enc = (byte[]) settings.get("passwordEnc");
    return enc == null ? null : Crypto.decrypt(masterKey, enc);
  }

  private static InternetAddress address(String email, String name) throws MessagingException {
    try {
      return name == null || name.isBlank() ? new InternetAddress(email) : new InternetAddress(email, name, "UTF-8");
    } catch (UnsupportedEncodingException e) {
      throw new MessagingException(e.getMessage(), e);
    }
  }
}
