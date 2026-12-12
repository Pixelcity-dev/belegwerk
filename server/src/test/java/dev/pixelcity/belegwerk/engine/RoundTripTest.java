// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.engine;

import dev.pixelcity.belegwerk.Json;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** create → validate (official KoSIT) → read, for every output format. */
class RoundTripTest {
  static InvoiceData sample() throws Exception {
    try (var in = RoundTripTest.class.getResourceAsStream("/sample-invoice.json")) {
      return Json.MAPPER.readValue(in, InvoiceData.class);
    }
  }

  static void assertValid(Report r) {
    assertEquals("valid", r.verdict(), () -> r.issues().toString());
  }

  @Test
  void totalsAreExact() throws Exception {
    var t = Generator.totals(sample());
    // 8*120 + 499.99 = 1459.99 @19% -> 277.40 ; 3*24.95 = 74.85 @7% -> 5.24
    assertEquals(new BigDecimal("1534.84"), t.net());
    assertEquals(new BigDecimal("282.64"), t.vat());
    assertEquals(new BigDecimal("1817.48"), t.gross());
    assertEquals(new BigDecimal("1817.48"), t.payable());
    assertEquals(2, t.breakdown().size());
    assertEquals(new BigDecimal("277.40"), t.breakdown().get(0).amount());
  }

  @Test
  void xrechnungCiiIsValid() throws Exception {
    byte[] cii = Generator.cii(sample(), "XRECHNUNG");
    Report r = TestEnv.validator().validate("x.xml", cii, false);
    assertValid(r);
    assertEquals("CII", r.syntax());
    assertEquals("XRechnung 3.0", r.profile());
    assertEquals("BEISPIEL-0001", Detect.inspect(cii).summary().number());
    assertEquals(0, new BigDecimal("1817.48").compareTo(Detect.inspect(cii).summary().grossAmount()));
  }

  @Test
  void xrechnungUblIsValid() throws Exception {
    byte[] ubl = Generator.ublFromCii(Generator.cii(sample(), "XRECHNUNG"));
    Report r = TestEnv.validator().validate("x.xml", ubl, false);
    assertValid(r);
    assertEquals("UBL", r.syntax());
  }

  @Test
  void creditNoteIsValid() throws Exception {
    var s = sample();
    var cn = new InvoiceData("381", "GS-0001", s.issueDate(), null, s.deliveryDate(), null, null, s.currency(),
        s.buyerReference(), null, s.number(), s.issueDate(), "Gutschrift, Verrechnung mit offener Rechnung.", null, s.seller(), s.buyer(), s.payment(), s.lines());
    assertValid(TestEnv.validator().validate("cn.xml", Generator.cii(cn, "XRECHNUNG"), false));
  }

  @Test
  void zugferdPdfPassesPdfaAndKosit() throws Exception {
    byte[] pdf = Generator.zugferdPdf(sample(), "EN16931", "de");
    Report r = TestEnv.validator().validate("x.pdf", pdf, false);
    assertValid(r);
    assertEquals("pdf", r.container());
    assertEquals("ZUGFeRD EN 16931", r.profile());
    assertTrue(r.engine().startsWith("KoSIT"));
  }

  @Test
  void readableHtmlContainsNumber() throws Exception {
    String html = Generator.renderHtml(Generator.cii(sample(), "XRECHNUNG"), "de");
    assertTrue(html.contains("BEISPIEL-0001"));
  }

  @Test
  void ublReadsBackIntoModel() throws Exception {
    byte[] ubl = Generator.ublFromCii(Generator.cii(sample(), "XRECHNUNG"));
    var inv = Generator.read(ubl);
    assertEquals("BEISPIEL-0001", inv.getNumber());
    assertEquals(3, inv.getZFItems().length);
  }

  @Test
  void manyLinesRoundPerLineThenPerRate() throws Exception {
    var s = sample();
    var lines = new ArrayList<InvoiceData.Line>();
    for (int i = 0; i < 50; i++) lines.add(new InvoiceData.Line("x" + i, null, new BigDecimal("0.333"), "C62", new BigDecimal("0.07"), "S", new BigDecimal("19"), null));
    var d = new InvoiceData("380", "N", s.issueDate(), s.dueDate(), s.deliveryDate(), null, null, "EUR", "R", null, null, null, null, null, s.seller(), s.buyer(), s.payment(), List.copyOf(lines));
    var t = Generator.totals(d);
    // each line 0.333*0.07 = 0.02331 -> 0.02 ; 50 lines -> 1.00 ; VAT 0.19
    assertEquals(new BigDecimal("1.00"), t.net());
    assertEquals(new BigDecimal("0.19"), t.vat());
    assertValid(TestEnv.validator().validate("m.xml", Generator.cii(d, "XRECHNUNG"), false));
  }
}
