// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.inbox;

import dev.pixelcity.belegwerk.auth.Crypto;
import dev.pixelcity.belegwerk.db.Db;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.search.FlagTerm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Polls IMAP mailboxes for invoice attachments (XML, PDF, ZIP) and hands them to the inbox. */
public final class MailPoller {
  private static final Logger log = LoggerFactory.getLogger(MailPoller.class);
  private final Db db;
  private final Inbox inbox;
  private final byte[] masterKey;
  private final long maxFile;

  public MailPoller(Db db, Inbox inbox, byte[] masterKey, long maxFile) {
    this.db = db;
    this.inbox = inbox;
    this.masterKey = masterKey;
    this.maxFile = maxFile;
  }

  public void start(ScheduledExecutorService ses) {
    ses.scheduleWithFixedDelay(this::pollDue, 30, 60, TimeUnit.SECONDS);
  }

  void pollDue() {
    try {
      for (var m : db.query("select id from mailboxes where enabled and (last_poll_at is null or "
          + "last_poll_at + make_interval(mins => poll_minutes) <= now())")) {
        poll((UUID) m.get("id"));
      }
    } catch (RuntimeException e) {
      log.warn("mailbox polling failed: {}", e.toString());
    }
  }

  /** Polls one mailbox now. Returns the number of attachments ingested; errors are stored on the mailbox. */
  public int poll(UUID mailboxId) {
    var mb = db.one("select * from mailboxes where id = ?", mailboxId);
    if (mb == null) return 0;
    int count = 0;
    String error = null;
    try (Store store = connect(mb)) {
      Folder folder = store.getFolder((String) mb.get("folder"));
      folder.open(Folder.READ_WRITE);
      Folder done = mb.get("processedFolder") == null ? null : store.getFolder((String) mb.get("processedFolder"));
      var moved = new ArrayList<Message>();
      for (Message msg : folder.search(new FlagTerm(new Flags(Flags.Flag.SEEN), false))) {
        var files = new ArrayList<Inbox.InFile>();
        collect(msg, files);
        boolean tooLarge = false;
        for (var f : files) {
          if (f.bytes() == null) {
            tooLarge = true;
            error = "Attachment " + f.name() + " exceeds the upload limit; the message was left unread";
            continue;
          }
          count += inbox.ingest((UUID) mb.get("orgId"), "mail", mailboxId, f, null, "mailbox:" + mb.get("name")).size();
        }
        if (tooLarge) continue; // never mark a message processed while one of its invoices is not in Belegwerk
        msg.setFlag(Flags.Flag.SEEN, true);
        if (done != null) moved.add(msg);
      }
      if (done != null && !moved.isEmpty()) {
        if (!done.exists()) done.create(Folder.HOLDS_MESSAGES);
        folder.copyMessages(moved.toArray(Message[]::new), done);
        for (Message m : moved) m.setFlag(Flags.Flag.DELETED, true);
      }
      folder.close(done != null);
    } catch (Exception e) {
      error = e.getClass().getSimpleName() + ": " + e.getMessage();
      log.warn("mailbox {} poll failed: {}", mailboxId, error);
    }
    db.update("update mailboxes set last_poll_at = now(), last_error = ?, processed_count = processed_count + ?, updated_at = now() where id = ?",
        error, count, mailboxId);
    return count;
  }

  /** Connects and opens the folder; throws with the server's message if anything fails. */
  public void test(Map<String, Object> mb) throws MessagingException {
    try (Store store = connect(mb)) {
      Folder f = store.getFolder((String) mb.get("folder"));
      f.open(Folder.READ_ONLY);
      f.close(false);
    }
  }

  private Store connect(Map<String, Object> mb) throws MessagingException {
    boolean tls = (Boolean) mb.get("tls");
    String proto = tls ? "imaps" : "imap";
    var p = new Properties();
    p.put("mail." + proto + ".connectiontimeout", "20000");
    p.put("mail." + proto + ".timeout", "30000");
    p.put("mail." + proto + ".writetimeout", "30000");
    if (tls) p.put("mail.imaps.ssl.checkserveridentity", "true");
    Store store = Session.getInstance(p).getStore(proto);
    String password = mb.get("password") != null ? (String) mb.get("password") : Crypto.decrypt(masterKey, (byte[]) mb.get("passwordEnc"));
    store.connect((String) mb.get("host"), (Integer) mb.get("port"), (String) mb.get("username"), password);
    return store;
  }

  private void collect(Part part, List<Inbox.InFile> out) throws MessagingException, IOException {
    if (part.isMimeType("multipart/*")) {
      Multipart mp = (Multipart) part.getContent();
      for (int i = 0; i < mp.getCount(); i++) collect(mp.getBodyPart(i), out);
      return;
    }
    String name = part.getFileName();
    if (name == null) return;
    String lower = name.toLowerCase();
    if (!(lower.endsWith(".xml") || lower.endsWith(".pdf") || lower.endsWith(".zip"))) return;
    try (InputStream in = part.getInputStream()) {
      out.add(new Inbox.InFile(name, readBounded(in, maxFile)));
    }
  }

  private static byte[] readBounded(InputStream in, long max) throws IOException {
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
}
