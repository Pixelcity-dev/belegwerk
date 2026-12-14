// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.invoices;

import dev.pixelcity.belegwerk.Json;
import dev.pixelcity.belegwerk.TestDb;
import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.auth.Auth;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.edition.Edition;
import dev.pixelcity.belegwerk.engine.InvoiceData;
import dev.pixelcity.belegwerk.engine.TestEnv;
import dev.pixelcity.belegwerk.mail.Mailer;
import dev.pixelcity.belegwerk.web.Problem;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CreditNoteRegressionTest {
  static Outgoing outgoing;
  static Auth.User user;
  static UUID org;

  @BeforeAll
  static void setUp() throws Exception {
    var db = TestDb.db();
    org = TestDb.newOrg();
    // Same seller data as ApiTest: XRechnung needs a seller contact and payment details to validate.
    db.update("update organizations set name = ?, street = ?, zip = ?, city = ?, country = ?, vat_id = ?, email = ?, "
            + "contact_name = ?, contact_phone = ?, contact_email = ?, iban = ?, bic = ?, payment_terms = ? where id = ?",
        "Verkäufer GmbH", "Musterstraße 1", "10115", "Berlin", "DE", "DE123456789", "rechnung@verkaeufer.invalid",
        "Erika Mustermann", "+49 30 1234567", "erika@beispiel.invalid", "DE02120300000000202051", "BYLADEM1001",
        "Zahlbar innerhalb von 30 Tagen.", org);
    UUID uid = Db.uuid7();
    db.update("insert into users (id, email, name, password_hash, language) values (?,?,?,?, 'de')",
        uid, "cn-" + uid + "@beispiel.invalid", "Tester", "x");
    user = new Auth.User(uid, "cn-" + uid + "@beispiel.invalid", "Tester", "de", false);
    var validator = TestEnv.validator();
    var archive = new Archive(Files.createTempDirectory("bw-cn"));
    outgoing = new Outgoing(db, archive, validator, new Edition("test", null, null, null, null), new Mailer(null));
  }

  private static UUID id(Map<String, Object> row) {
    return (UUID) row.get("id");
  }

  /** Two full credit notes for one invoice must not both be issued. */
  @Test
  void secondFullCreditNoteForSameInvoiceIsRefused() throws Exception {
    InvoiceData d = Json.MAPPER.readValue(
        CreditNoteRegressionTest.class.getResourceAsStream("/sample-invoice.json"), InvoiceData.class);
    UUID invoice = id(outgoing.create(org, user, d, null));
    outgoing.finalise(org, invoice, user, null);

    // Both drafts are created while the original is still open.
    UUID cn1 = id(outgoing.creditNote(org, invoice, user));
    UUID cn2 = id(outgoing.creditNote(org, invoice, user));

    outgoing.finalise(org, cn1, user, null);
    Problem p = assertThrows(Problem.class, () -> outgoing.finalise(org, cn2, user, null),
        "a second full credit note for the same invoice was issued");
    assertEquals(409, p.status);
  }
}
