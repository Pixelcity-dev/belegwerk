// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.engine;

import org.mustangproject.BankDetails;
import org.mustangproject.CII.CIIToUBL;
import org.mustangproject.Contact;
import org.mustangproject.Invoice;
import org.mustangproject.Item;
import org.mustangproject.Product;
import org.mustangproject.TradeParty;
import org.mustangproject.ZUGFeRD.Profiles;
import org.mustangproject.ZUGFeRD.TransactionCalculator;
import org.mustangproject.ZUGFeRD.ZUGFeRD2PullProvider;
import org.mustangproject.ZUGFeRD.ZUGFeRDExporterFromPDFA;
import org.mustangproject.ZUGFeRD.ZUGFeRDInvoiceImporter;
import org.mustangproject.ZUGFeRD.ZUGFeRDVisualizer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

/**
 * Builds e-invoices with Mustangproject: CII (XRechnung or ZUGFeRD profile), UBL via Mustang's
 * CII-to-UBL conversion, and ZUGFeRD PDF/A-3. Totals come from Mustang's TransactionCalculator, the
 * same code that writes the amounts into the XML, so the preview and the document cannot disagree.
 */
public final class Generator {
  private Generator() {}

  public record VatLine(String category, BigDecimal rate, BigDecimal basis, BigDecimal amount) {}

  public record Totals(BigDecimal net, BigDecimal vat, BigDecimal gross, BigDecimal payable, List<VatLine> breakdown) {}

  /** Output formats. */
  public enum Format { XRECHNUNG_CII, XRECHNUNG_UBL, ZUGFERD_PDF }

  public static Totals totals(InvoiceData d) {
    var calc = new TransactionCalculator(toMustang(d));
    var lines = calc.getTaxDetails().stream()
        .map(v -> new VatLine(v.getCategoryCode(), scale(v.getApplicablePercent()), scale(v.getBasis()), scale(v.getCalculated())))
        .sorted(Comparator.comparing(VatLine::rate).reversed())
        .toList();
    BigDecimal net = scale(calc.getTaxBasis());
    BigDecimal gross = scale(calc.getGrandTotal());
    return new Totals(net, gross.subtract(net), gross, scale(calc.getDuePayable()), lines);
  }

  /** profile: XRECHNUNG, EN16931 or EXTENDED. */
  public static byte[] cii(InvoiceData d, String profile) {
    var p = new ZUGFeRD2PullProvider();
    p.setProfile(Profiles.getByName(profile));
    p.generateXML(toMustang(d));
    return p.getXML();
  }

  public static byte[] ublFromCii(byte[] cii) throws IOException {
    Path dir = Files.createTempDirectory("bw-ubl");
    try {
      Path in = Files.write(dir.resolve("in.xml"), cii);
      Path out = dir.resolve("out.xml");
      new CIIToUBL().convert(in.toFile(), out.toFile());
      return Files.readAllBytes(out);
    } finally {
      deleteTree(dir);
    }
  }

  /** ZUGFeRD 2.x hybrid: a readable PDF/A-3 with the CII embedded as factur-x.xml. profile: EN16931, EXTENDED or XRECHNUNG. */
  public static byte[] zugferdPdf(InvoiceData d, String profile, String lang) throws IOException {
    byte[] xml = cii(d, profile);
    byte[] visual = renderPdf(xml, lang);
    try (var exp = new ZUGFeRDExporterFromPDFA()) {
      exp.load(visual); // picks the A-1 or A-3 exporter from the input
      exp.setProducer("Belegwerk");
      exp.setCreator("Belegwerk");
      exp.setProfile(Profiles.getByName(profile));
      exp.setXML(xml);
      var out = new ByteArrayOutputStream();
      exp.export(out);
      return out.toByteArray();
    }
  }

  /** Readable PDF/A-1 of any CII or UBL invoice (official XRechnung visualisation stylesheets via Mustang). */
  public static byte[] renderPdf(byte[] xml, String lang) throws IOException {
    // toPDF takes the XML content (unlike visualize, which takes a file path)
    byte[] pdf = new ZUGFeRDVisualizer().toPDF(new String(xml, java.nio.charset.StandardCharsets.UTF_8), language(lang));
    if (pdf == null) throw new IOException("PDF rendering failed");
    return pdf;
  }

  /** Readable HTML of any CII or UBL invoice. */
  public static String renderHtml(byte[] xml, String lang) throws IOException {
    Path dir = Files.createTempDirectory("bw-html");
    try {
      Path in = Files.write(dir.resolve("invoice.xml"), xml);
      return new ZUGFeRDVisualizer().visualize(in.toString(), language(lang));
    } catch (javax.xml.transform.TransformerException e) {
      throw new IOException(e);
    } finally {
      deleteTree(dir);
    }
  }

  /** Reads a CII or UBL invoice into Mustang's model (used for UBL→CII conversion and JSON extraction). */
  public static Invoice read(byte[] xml) throws IOException {
    try {
      var imp = new ZUGFeRDInvoiceImporter();
      imp.fromXML(new String(xml, java.nio.charset.StandardCharsets.UTF_8));
      return imp.extractInvoice();
    } catch (Exception e) {
      throw new IOException("Rechnung konnte nicht gelesen werden / could not read invoice: " + e.getMessage(), e);
    }
  }

  static Invoice toMustang(InvoiceData d) {
    var inv = new Invoice()
        .setNumber(d.number())
        .setIssueDate(date(d.issueDate()))
        .setCurrency(d.currency() == null ? "EUR" : d.currency())
        .setSender(party(d.seller()))
        .setRecipient(party(d.buyer()));
    var pay = d.payment();
    if (pay != null && pay.iban() != null && !pay.iban().isBlank()) {
      String iban = pay.iban().replace(" ", "");
      inv.getSender().addBankDetails(pay.bic() == null || pay.bic().isBlank() ? new BankDetails(iban) : new BankDetails(iban, pay.bic()));
    }
    if (d.dueDate() != null) inv.setDueDate(date(d.dueDate()));
    if (d.deliveryDate() != null) inv.setDeliveryDate(date(d.deliveryDate()));
    if (d.periodStart() != null && d.periodEnd() != null) inv.setDetailedDeliveryPeriod(date(d.periodStart()), date(d.periodEnd()));
    if (d.buyerReference() != null) inv.setReferenceNumber(d.buyerReference());
    if (d.orderReference() != null) inv.setBuyerOrderReferencedDocumentID(d.orderReference());
    if (d.paymentTerms() != null) inv.setPaymentTermDescription(d.paymentTerms());
    if (d.note() != null && !d.note().isBlank()) inv.addNote(d.note());
    if ("381".equals(d.typeCode())) inv.setCreditNote();
    if ("384".equals(d.typeCode())) inv.setCorrection(d.precedingInvoice());
    if (d.precedingInvoice() != null) {
      inv.setInvoiceReferencedDocumentID(d.precedingInvoice());
    }
    if (d.lines() != null) {
      for (var l : d.lines()) {
        var prod = new Product(l.name(), l.description() == null ? "" : l.description(),
            l.unit() == null ? "H87" : l.unit(), l.vatRate());
        prod.setTaxCategoryCode(l.vatCategory() == null ? "S" : l.vatCategory());
        if (l.exemptionReason() != null && !l.exemptionReason().isBlank()) prod.setTaxExemptionReason(l.exemptionReason());
        inv.addItem(new Item(prod, l.unitPrice(), l.quantity()));
      }
    }
    return inv;
  }

  private static TradeParty party(InvoiceData.Party p) {
    if (p == null) return new TradeParty();
    var t = new TradeParty(p.name(), nz(p.street()), nz(p.zip()), nz(p.city()), p.country() == null ? "DE" : p.country());
    if (p.vatId() != null && !p.vatId().isBlank()) t.addVATID(p.vatId());
    if (p.taxId() != null && !p.taxId().isBlank()) t.setTaxID(p.taxId());
    if (p.email() != null && !p.email().isBlank()) t.setEmail(p.email());
    if (p.contactName() != null && !p.contactName().isBlank()) {
      t.setContact(new Contact(p.contactName(), nz(p.contactPhone()), nz(p.contactEmail())));
    }
    return t;
  }

  private static ZUGFeRDVisualizer.Language language(String lang) {
    return "en".equals(lang) ? ZUGFeRDVisualizer.Language.EN : ZUGFeRDVisualizer.Language.DE;
  }

  private static Date date(LocalDate d) { return Date.from(d.atStartOfDay(ZoneId.systemDefault()).toInstant()); }

  private static String nz(String s) { return s == null ? "" : s; }

  private static BigDecimal scale(BigDecimal b) { return b == null ? null : b.setScale(2, RoundingMode.HALF_UP); }

  static void deleteTree(Path dir) {
    try (var s = Files.walk(dir)) {
      s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
    } catch (IOException ignored) {
      // temp dir cleanup only
    }
  }

  static ByteArrayInputStream in(byte[] b) { return new ByteArrayInputStream(b); }
}
